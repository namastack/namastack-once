package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Fingerprint behavior shared by JDBC and MongoDB. */
interface OnceFingerprintContract {
    val once: DefaultIdempotencyOperations

    @Test
    fun `compares a fingerprint only within the same part version`() {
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
    fun `compares several parts only when all versions match`() {
        val keyOnlyRequest = IdempotencyRequest.of("fingerprint", "parts")

        fun request(vararg parts: Pair<String, Int>) = keyOnlyRequest.withFingerprint(fingerprint(*parts))
        once.executeWithoutResult(request("product" to 1, "10.00" to 3)) {}

        assertThat(retry(request("product" to 1, "10.00" to 3))).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(request("product" to 1, "20.00" to 3))).isInstanceOf(IdempotencyResult.Mismatch::class.java)
        assertThat(retry(request("product" to 1, "20.00" to 4))).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(retry(request("product" to 1, "20.00" to 3, "EUR" to 1)))
            .isInstanceOf(IdempotencyResult.Duplicate::class.java)
    }

    @Test
    fun `stores and compares the largest supported fingerprint`() {
        val keyOnlyRequest = IdempotencyRequest.of("fingerprint", "size")
        val parts = Array(16) { "é".repeat(10_000) to Int.MAX_VALUE }
        val request = keyOnlyRequest.withFingerprint(fingerprint(*parts))
        assertThat(once.executeWithoutResult(request) {}.wasExecuted()).isTrue()

        assertThat(retry(request)).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        parts[15] = "different" to Int.MAX_VALUE
        assertThat(retry(keyOnlyRequest.withFingerprint(fingerprint(*parts))))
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

    private fun fingerprint(vararg parts: Pair<String, Int>): RequestFingerprint {
        val builder = RequestFingerprint.builder()
        parts.forEach { (value, version) -> builder.add(value, version) }

        return builder.build()
    }
}
