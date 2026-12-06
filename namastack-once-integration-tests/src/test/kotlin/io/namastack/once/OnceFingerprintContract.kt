package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Fingerprint behavior shared by JDBC and MongoDB. */
interface OnceFingerprintContract {
    val once: DefaultIdempotencyOperations

    @Test
    fun `compares a fingerprint only within the same version`() {
        val keyOnlyRequest = IdempotencyRequest.of("fingerprint", "shared-key")
        val original = keyOnlyRequest.withFingerprint("☕:,", 2)
        assertThat(once.execute(original) { "created" }).isEqualTo(IdempotencyResult.executed("created"))

        assertThat(retry(original)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        val mismatch = retry(keyOnlyRequest.withFingerprint("different", 2))
        assertThat(mismatch).isInstanceOf(IdempotencyResult.Mismatch::class.java)
        assertThat(mismatch.fold({ "executed" }, { "duplicate" }, { it.key })).isEqualTo("shared-key")
        assertThat(retry(keyOnlyRequest.withFingerprint("different", 3)))
            .isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(keyOnlyRequest)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(original)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
    }

    @Test
    fun `stores and compares a large Unicode value at the maximum version`() {
        val keyOnlyRequest = IdempotencyRequest.of("fingerprint", "size")
        val request = keyOnlyRequest.withFingerprint("é".repeat(10_000), Int.MAX_VALUE)
        assertThat(once.executeWithoutResult(request) {}.wasExecuted()).isTrue()

        assertThat(retry(request)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(keyOnlyRequest.withFingerprint("different", Int.MAX_VALUE)))
            .isInstanceOf(IdempotencyResult.Mismatch::class.java)
    }

    @Test
    fun `retrying an unfingerprinted marker cannot establish a fingerprint`() {
        val request = IdempotencyRequest.of("fingerprint", "unfingerprinted")
        once.executeWithoutResult(request) {}
        for (value in listOf("first", "different")) {
            assertThat(retry(request.withFingerprint(value))).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        }
    }

    private fun retry(request: IdempotencyRequest) = once.executeWithoutResult(request) { error("must skip") }
}
