package io.namastack.once

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

/**
 * Hashes an ordered list of strings into one SHA-256 digest.
 *
 * Each UTF-8 component is preceded by its four-byte big-endian byte length. This prevents component
 * boundaries from becoming ambiguous, even when a value contains delimiters. Persisted markers depend
 * on this representation, which must remain stable across releases.
 *
 * @author Aleksander Zamojski
 * @since 0.2.0
 */
internal object LengthPrefixedSha256 {
    /**
     * Hashes the components in order without trimming or changing them.
     *
     * @param components Strings contributing to the digest.
     * @return The 64-character lowercase hexadecimal SHA-256 digest.
     */
    fun hash(components: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        components.forEach { appendComponent(digest, it) }

        return HexFormat.of().formatHex(digest.digest())
    }

    private fun appendComponent(
        digest: MessageDigest,
        component: String,
    ) {
        val componentBytes = component.toByteArray(UTF_8)
        val byteLengthPrefix = ByteBuffer.allocate(Int.SIZE_BYTES).putInt(componentBytes.size).array()

        digest.update(byteLengthPrefix)
        digest.update(componentBytes)
    }
}
