package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test

class RequestFingerprintTest {
    @Test
    fun `a programmatic provider supplies the value and version`() {
        val request = IdempotencyRequest.of("order", "key").withFingerprint(42, NumberProvider())

        assertThat(request.fingerprint).isEqualTo(RequestFingerprint("number-42", 3))
    }

    @Test
    fun `rejects versions below 1`() {
        assertThatIllegalArgumentException()
            .isThrownBy { RequestFingerprint("a", 0) }
            .withMessageContaining("at least 1")
    }

    /** Accepts a supertype of the subject and declares its own version. */
    private class NumberProvider : IdempotencyFingerprintProvider<Number> {
        override fun fingerprint(subject: Number) = "number-$subject"

        override fun version() = 3
    }
}
