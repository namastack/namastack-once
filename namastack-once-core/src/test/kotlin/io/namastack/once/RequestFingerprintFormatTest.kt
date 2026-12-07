package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.charset.CharacterCodingException

class RequestFingerprintFormatTest {
    private val hashOfA = "72ff6b02949dad95006c343e3db3150090d3afb49f6bbdb92fdc17607997a85c"
    private val otherHash = "0".repeat(64)

    @Test
    fun `rejects an unpaired surrogate while accepting a literal question mark`() {
        assertThat(encode("?")).startsWith("1:")
        assertThrows<CharacterCodingException> { encode("\uD800") }
        assertThrows<CharacterCodingException> { encode("\uDC00") }
    }

    @Test
    fun `stored form matches fixed persistence vectors`() {
        assertThat(encode("a")).isEqualTo("1:$hashOfA")
        assertThat(encode("", 2)).isEqualTo("2:df3f619804a92fdb4057192dc43dd748ea778adc52bc498ce80524c014b81119")
        assertThat(encode("é".repeat(10_000), Int.MAX_VALUE)).hasSize(75)
    }

    @Test
    fun `different hashes mismatch only for the same version`() {
        assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", "1:$hashOfA")).isFalse()
        assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", "1:$otherHash")).isTrue()
    }

    @Test
    fun `missing and incompatible fingerprints produce no mismatch`() {
        for (stored in listOf(null, "2:$otherHash", "12:$otherHash", "1,1:$otherHash", "v2/1:$otherHash")) {
            assertThat(RequestFingerprintFormat.isMismatch("1:$hashOfA", stored))
                .describedAs("stored %s", stored)
                .isFalse()
        }
    }

    private fun encode(
        value: String,
        version: Int = 1,
    ): String = RequestFingerprintFormat.encode(RequestFingerprint(value, version))
}
