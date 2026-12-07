package io.namastack.once

import io.namastack.once.retention.DurationIdempotencyRetentionPolicy
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.queryForObject
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.nio.charset.CharacterCodingException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class H2OnceIntegrationTest : AbstractOnceIntegrationTest() {
    override val database: String = "h2"

    override fun createDataSource(): DataSource =
        DriverManagerDataSource("jdbc:h2:mem:once_${UUID.randomUUID()};DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=3000", "sa", "")

    @Test
    fun `malformed identities and fingerprints never reserve a marker or invoke the action`() {
        val valid = IdempotencyRequest.of("?", "?")
        val invalid =
            listOf(
                IdempotencyRequest.of("\uD800", "?"),
                IdempotencyRequest.of("?", "\uDC00"),
                valid.withFingerprint("\uD800"),
            )

        invalid.forEach { request ->
            assertThatThrownBy { once.executeWithoutResult(request) { error("must skip") } }
                .isInstanceOf(CharacterCodingException::class.java)
        }
        assertThat(jdbc.queryForObject<Int>("SELECT COUNT(*) FROM once_marker")).isZero()
        assertThat(once.executeWithoutResult(valid.withFingerprint("?")) {}.wasExecuted()).isTrue()
    }

    @Test
    fun `only fingerprinted conflicts read the marker and a missing marker after rollback skips the action`() {
        var reads = 0
        val repository =
            object : IdempotencyMarkerRepository by markerRepository {
                override fun findRequestFingerprint(keyHash: String): String? {
                    check(!TransactionSynchronizationManager.isActualTransactionActive())
                    reads++
                    // Simulate cleanup winning the race between rollback and the read.
                    jdbc.update("DELETE FROM once_marker WHERE idempotency_hash = ?", keyHash)
                    return markerRepository.findRequestFingerprint(keyHash)
                }
            }
        val operations = DefaultIdempotencyOperations(manager, repository, IdempotencyKeyNormalizer(), clock)
        val plain = request("cleanup-race")
        val fingerprinted = plain.withFingerprint("value")
        operations.executeWithoutResult(fingerprinted) { effect("created") }
        operations.executeWithoutResult(plain) { error("must skip") }
        assertThat(reads).isZero()

        val result = operations.executeWithoutResult(fingerprinted) { error("must skip") }
        assertThat(result).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(reads).isEqualTo(1)
        assertThat(effects()).isEqualTo(1)
    }

    @Test
    fun `transaction-aware datasource proxies preserve atomic writes and marker cleanup`() {
        val proxy = TransactionAwareDataSourceProxy(dataSource)
        val proxyManager = JdbcTransactionManager(proxy)
        val repository = createTestRepository(proxy, proxyManager)
        val proxyOnce = DefaultIdempotencyOperations(proxyManager, repository, IdempotencyKeyNormalizer(), clock)
        val identity =
            request("proxied").withRetentionPolicy(DurationIdempotencyRetentionPolicy(Duration.ofSeconds(1)))

        assertThatThrownBy {
            proxyOnce.executeWithoutResult(identity) {
                effect("proxied")
                error("proxy action failure")
            }
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessage("proxy action failure")
        assertThat(markers()).isZero()
        assertThat(effects()).isZero()

        proxyOnce.executeWithoutResult(identity) {
            effect("proxied")
        }
        assertThat(proxyOnce.executeWithoutResult(identity) { error("duplicate must skip") }.wasExecuted()).isFalse()
        assertThat(markers()).isEqualTo(1)
        assertThat(effects()).isEqualTo(1)

        clock.advance(Duration.ofSeconds(1))
        TransactionTemplate(proxyManager).executeWithoutResult { outer ->
            // Bind a proxy connection before cleanup starts its independent transaction.
            assertThat(JdbcTemplate(proxy).queryForObject<Int>("SELECT COUNT(*) FROM once_marker"))
                .isEqualTo(1)
            assertThat(repository.cleanup(clock.instant(), 10)).isEqualTo(1)
            outer.setRollbackOnly()
        }
        assertThat(markers()).isZero()
        assertThat(effects()).isEqualTo(1)
    }

    @Test
    fun `lock timeout is a technical failure and never a duplicate`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val first =
                executor.submit<IdempotencyResult<Void?>> {
                    once.executeWithoutResult(request("locked")) {
                        entered.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                    }
                }
            check(entered.await(10, TimeUnit.SECONDS))
            assertThatThrownBy {
                once.executeWithoutResult(request("locked")) { error("timed-out action must not run") }
            }.isInstanceOf(DataAccessException::class.java)
            release.countDown()
            assertThat(first.get(10, TimeUnit.SECONDS).wasExecuted())
                .isTrue()
            assertThat(markers()).isEqualTo(1)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }
}
