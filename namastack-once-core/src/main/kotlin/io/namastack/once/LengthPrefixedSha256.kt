package io.namastack.once

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

/**
 * Hashes an ordered sequence of strings into one SHA-256 digest.
 *
 * Each component is preceded by its four-byte big-endian byte length. This prevents component
 * boundaries from becoming ambiguous, even when a value contains delimiters. Persisted markers depend
 * on this representation, which must remain stable across releases.
 *
 * @author Aleksander Zamojski
 * @since 0.2.0
 */
internal object LengthPrefixedSha256 {
    /**
     * Encodes each component as strict UTF-8 before hashing it.
     *
     * @param components Strings supplied by the caller in hash order.
     * @return The 64-character lowercase hexadecimal SHA-256 digest.
     * @throws java.nio.charset.CharacterCodingException if any component contains malformed UTF-16.
     */
    fun hash(vararg components: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        components.forEach { appendComponent(digest, it) }

        return HexFormat.of().formatHex(digest.digest())
    }

    private fun appendComponent(
        digest: MessageDigest,
        component: String,
    ) {
        val componentBytes = component.encodeToByteArray(throwOnInvalidSequence = true)
        val byteLengthPrefix = ByteBuffer.allocate(Int.SIZE_BYTES).putInt(componentBytes.size).array()

        digest.update(byteLengthPrefix)
        digest.update(componentBytes)
    }
}
