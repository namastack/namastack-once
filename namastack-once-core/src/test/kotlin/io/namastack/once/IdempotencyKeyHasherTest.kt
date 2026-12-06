package io.namastack.once

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.charset.CharacterCodingException

class IdempotencyKeyHasherTest {
    private val hasher = IdempotencyKeyHasher()

    @Test
    fun `rejects malformed UTF-16 in either identity component and preserves valid supplementary characters`() {
        for (invalid in listOf("\uD800", "\uDC00")) {
            assertThrows<CharacterCodingException> { hasher.hash(invalid, "key") }
            assertThrows<CharacterCodingException> { hasher.hash("scope", invalid) }
        }
        assertThat(hasher.hash("?", "😀")).isEqualTo("89aaa4ae982784ce8ce1040264670c5588c6042c2833003f2c8cc48961ff0fb3")
    }

    @Test
    fun `framing prevents concatenation ambiguity and preserves exact string contents`() {
        assertThat(hasher.hash("ab", "c")).isNotEqualTo(hasher.hash("a", "bc"))
        assertThat(hasher.hash("op", " key")).isNotEqualTo(hasher.hash("op", "key"))
        assertThat(hasher.hash("op", "A")).isNotEqualTo(hasher.hash("op", "a"))
    }

    @Test
    fun `identity matches a fixed UTF-8 length-framed persistence vector`() {
        assertThat(
            hasher.hash("invoice.create", "ä/123"),
        ).isEqualTo("a8ee7ac9b4ad3c16d67488f05481851d3c5166572716db8f522f79889a294f10")
    }
}
