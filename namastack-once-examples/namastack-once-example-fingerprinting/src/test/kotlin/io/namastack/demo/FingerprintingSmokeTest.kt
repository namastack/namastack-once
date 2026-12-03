package io.namastack.demo

import io.namastack.once.IdempotencyOperations
import io.namastack.once.IdempotencyRequest
import io.namastack.once.IdempotencyResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.queryForList
import java.util.Currency
import java.util.UUID

@SpringBootTest
class FingerprintingSmokeTest {
    @Autowired private lateinit var annotated: IdempotentPaymentHandler
    @Autowired private lateinit var programmatic: ProgrammaticPaymentHandler
    @Autowired private lateinit var once: IdempotencyOperations
    @Autowired private lateinit var jdbc: JdbcTemplate

    private val requestId = UUID.randomUUID()
    private val payment = PaymentCommand(1250, Currency.getInstance("EUR"), UUID.randomUUID())

    @Test
    fun `a retry may change the trace ID while amount and currency identify changed payments`() {
        assertThat(annotated.record(requestId, payment)).isInstanceOf(IdempotencyResult.Executed::class.java)
        val retry = payment.copy(traceId = UUID.randomUUID())
        assertThat(programmatic.record(requestId, retry)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(annotated.record(requestId, retry.copy(amountMinor = 1500)))
            .isInstanceOf(IdempotencyResult.Mismatch::class.java)
        assertThat(programmatic.record(requestId, retry.copy(currency = Currency.getInstance("USD"))))
            .isInstanceOf(IdempotencyResult.Mismatch::class.java)

        val amounts = jdbc.queryForList<Long>("SELECT amount_minor FROM demo_payment WHERE request_id = ?", requestId)
        assertThat(amounts).containsExactly(1250L)
    }

    @Test
    fun `a new provider version skips an existing payment`() {
        assertThat(programmatic.record(requestId, payment)).isInstanceOf(IdempotencyResult.Executed::class.java)
        val nextVersion = IdempotencyRequest.of(PAYMENT_SCOPE, requestId)
            .withFingerprint("value-from-a-new-computation", version = 2)
        val result = once.executeWithoutResult(nextVersion) { error("A version change must skip the payment") }
        assertThat(result).isInstanceOf(IdempotencyResult.Duplicate::class.java)
    }
}
