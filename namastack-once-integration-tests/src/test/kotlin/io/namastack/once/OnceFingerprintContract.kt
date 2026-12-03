package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test

/** Fingerprint behavior shared by JDBC and MongoDB. */
interface OnceFingerprintContract {
    val once: DefaultIdempotencyOperations

    @Test
    fun `compares a fingerprint only within the same provider version`() {
        val key = IdempotencyRequest.of("fingerprint", "shared-key")
        val original = key.withFingerprint("☕:,", 2)
        assertThat(once.execute(original) { "created" }).isEqualTo(IdempotencyResult.executed("created"))

        fun retry(request: IdempotencyRequest) = once.executeWithoutResult(request) { error("must skip") }

        assertThat(retry(original)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        val mismatch = retry(key.withFingerprint("different", 2))
        assertThat(mismatch).isInstanceOf(IdempotencyResult.Mismatch::class.java)
        assertThat(mismatch.fold({ "executed" }, { "duplicate" }, { it.key })).isEqualTo("shared-key")
        assertThat(retry(key.withFingerprint("different", 3))).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(key)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(original)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
    }

    @Test
    fun `rejects oversized fingerprints before reservation and stores the largest supported value`() {
        val key = IdempotencyRequest.of("fingerprint", "size")
        val largest = "a".repeat(380)
        assertThatIllegalArgumentException()
            .isThrownBy {
                once.executeWithoutResult(key.withFingerprint(largest + "a")) { error("must skip") }
            }.withMessageContaining("512")
        val request = key.withFingerprint(largest)
        assertThat(once.executeWithoutResult(request) {}.wasExecuted()).isTrue()
        assertThat(
            once.executeWithoutResult(request) {
                error("must skip")
            },
        ).isInstanceOf(IdempotencyResult.Duplicate::class.java)
    }

    @Test
    fun `retrying an unfingerprinted marker cannot establish a fingerprint`() {
        val request = IdempotencyRequest.of("fingerprint", "legacy")
        once.executeWithoutResult(request) {}
        for (value in listOf("first", "different")) {
            val result =
                once.executeWithoutResult(request.withFingerprint(value)) {
                    error("must skip")
                }
            assertThat(result).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        }
    }
}
