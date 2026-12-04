package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test

class RequestFingerprintCodecTest {
    private val encoded = RequestFingerprintCodec.encode(RequestFingerprint("a"))

    @Test
    fun `rejects oversized input before UTF-8 conversion`() {
        val oversized = RequestFingerprint("a".repeat(512) + '\uD800')
        assertThatIllegalArgumentException()
            .isThrownBy { RequestFingerprintCodec.encode(oversized) }
            .withMessageContaining("512")
    }

    @Test
    fun `applies the encoded limit to multibyte values`() {
        val largest = "é".repeat(190)
        assertThat(RequestFingerprintCodec.encode(RequestFingerprint(largest))).hasSize(512)
        val oversized = RequestFingerprint(largest + "é")
        assertThatIllegalArgumentException()
            .isThrownBy { RequestFingerprintCodec.encode(oversized) }
            .withMessageContaining("512")
    }

    @Test
    fun `encodes and compares a single versioned value including an empty value`() {
        assertThat(encoded).isEqualTo("v1/1:YQ")
        assertThat(RequestFingerprintCodec.isMismatch(encoded, "v1/1:YQ")).isFalse()
        assertThat(RequestFingerprintCodec.isMismatch(encoded, "v1/1:Yg")).isTrue()
        assertThat(RequestFingerprintCodec.isMismatch(encoded, "v1/1:")).isTrue()
        assertThat(RequestFingerprintCodec.encode(RequestFingerprint("", 2))).isEqualTo("v1/2:")
    }

    @Test
    fun `missing and incompatible fingerprints produce no mismatch`() {
        for (stored in listOf(null, "v2/1:Yg", "v1/2:Yg", "v1/12:Yg", "v1/1")) {
            assertThat(
                RequestFingerprintCodec.isMismatch(encoded, stored),
            ).describedAs("stored %s", stored).isFalse()
        }
    }
}
