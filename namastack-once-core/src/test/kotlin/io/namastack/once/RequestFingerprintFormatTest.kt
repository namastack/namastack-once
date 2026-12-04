package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RequestFingerprintFormatTest {
    private val hashOfA = "72ff6b02949dad95006c343e3db3150090d3afb49f6bbdb92fdc17607997a85c"
    private val otherHash = "0".repeat(64)

    @Test
    fun `stored form matches fixed persistence vectors`() {
        assertThat(encode("a" to 1)).isEqualTo("1:$hashOfA")
        assertThat(encode("" to 2)).isEqualTo("2:df3f619804a92fdb4057192dc43dd748ea778adc52bc498ce80524c014b81119")
        assertThat(encode("a" to 1, "b" to 3))
            .isEqualTo("1,3:16275ef0f5d0eb9dd9e0a53277549fda5c886358a6872df23c797b13e11455bc")
    }

    @Test
    fun `part boundaries and order contribute to the hash`() {
        assertThat(encode("ab" to 1, "c" to 1)).isNotEqualTo(encode("a" to 1, "bc" to 1))
        assertThat(encode("a" to 1, "b" to 1)).isNotEqualTo(encode("b" to 1, "a" to 1))
    }

    @Test
    fun `the largest fingerprint occupies 240 characters`() {
        val parts = Array(16) { "x".repeat(1000) to Int.MAX_VALUE }

        assertThat(encode(*parts)).hasSize(240)
    }

    @Test
    fun `different hashes mismatch only for equal version lists`() {
        assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", "1:$hashOfA")).isFalse()
        assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", "1:$otherHash")).isTrue()
        assertThat(RequestFingerprintFormat.isMismatch("1,3:$hashOfA", "1,3:$otherHash")).isTrue()
        assertThat(RequestFingerprintFormat.isMismatch("1,3:$hashOfA", "1,4:$otherHash")).isFalse()
        assertThat(RequestFingerprintFormat.isMismatch("1,3:$hashOfA", "1:$otherHash")).isFalse()
    }

    @Test
    fun `missing and incompatible fingerprints produce no mismatch`() {
        for (stored in listOf(null, "2:$otherHash", "12:$otherHash", "1,1:$otherHash", "v2/1:$otherHash")) {
            assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", stored))
                .describedAs("stored %s", stored)
                .isFalse()
        }
    }

    private fun encode(vararg parts: Pair<String, Int>): String {
        val builder = RequestFingerprint.builder()
        parts.forEach { (value, version) -> builder.add(value, version) }

        return RequestFingerprintFormat.encode(builder.build())
    }
}
