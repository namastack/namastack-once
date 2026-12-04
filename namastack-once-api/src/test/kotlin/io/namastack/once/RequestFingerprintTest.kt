package io.namastack.once

import io.namastack.once.RequestFingerprint.Part
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test

class RequestFingerprintTest {
    @Test
    fun `builder keeps values and provider versions in order`() {
        val fingerprint =
            RequestFingerprint
                .builder()
                .add("first")
                .add("second", 2)
                .add(42, NumberProvider())
                .build()

        assertThat(fingerprint.parts).containsExactly(Part("first", 1), Part("second", 2), Part("number-42", 3))
    }

    @Test
    fun `equality depends on the parts and their order`() {
        val fingerprint = fingerprint("a", "b")

        assertThat(fingerprint).isEqualTo(fingerprint("a", "b")).hasSameHashCodeAs(fingerprint("a", "b"))
        assertThat(fingerprint).isNotEqualTo(fingerprint("b", "a"))
    }

    @Test
    fun `later builder changes do not affect a built fingerprint`() {
        val builder = RequestFingerprint.builder().add("a")
        val fingerprint = builder.build()

        builder.add("b")

        assertThat(fingerprint).isEqualTo(fingerprint("a"))
    }

    @Test
    fun `accepts between 1 and 16 parts`() {
        assertThat(fingerprint(*Array(16) { "a" }).parts).hasSize(16)
        for (count in listOf(0, 17)) {
            assertThatIllegalArgumentException()
                .isThrownBy { fingerprint(*Array(count) { "a" }) }
                .withMessageContaining("between 1 and 16 parts")
        }
    }

    @Test
    fun `rejects versions below 1`() {
        assertThatIllegalArgumentException()
            .isThrownBy { RequestFingerprint.builder().add("a", 0) }
            .withMessageContaining("at least 1")
    }

    private fun fingerprint(vararg values: String): RequestFingerprint {
        val builder = RequestFingerprint.builder()
        values.forEach { builder.add(it) }

        return builder.build()
    }

    /** Accepts a supertype of the subject and declares its own version. */
    private class NumberProvider : IdempotencyFingerprintProvider<Number> {
        override fun fingerprint(subject: Number) = "number-$subject"

        override fun version() = 3
    }
}
