package io.namastack.once

import java.util.Base64

/**
 * Encodes and compares the fingerprint stored with a marker.
 *
 * The v1 format prefixes the unpadded Base64url representation of the UTF-8 value with the
 * format and provider versions. JDBC and MongoDB share the same 512-character limit.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal object RequestFingerprintCodec {
    private const val PREFIX = "v1/"
    private const val MAX_LENGTH = 512
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /**
     * Encodes the fingerprint before Once opens the reservation transaction.
     *
     * @param fingerprint Application value and provider version for this invocation.
     * @return ASCII representation suitable for marker storage.
     * @throws IllegalArgumentException if the complete encoding exceeds 512 characters.
     * @throws java.nio.charset.CharacterCodingException if the value cannot be encoded as UTF-8.
     */
    fun encode(fingerprint: RequestFingerprint): String {
        // The encoded value is at least as long as the original UTF-16 string.
        requireFits(fingerprint.value.length)

        val bytes = fingerprint.value.encodeToByteArray(throwOnInvalidSequence = true)
        val encoded = "$PREFIX${fingerprint.version}:${encoder.encodeToString(bytes)}"
        requireFits(encoded.length)

        return encoded
    }

    private fun requireFits(length: Int) {
        require(length <= MAX_LENGTH) { "Encoded request fingerprint must not exceed $MAX_LENGTH characters" }
    }

    /**
     * Compares a retry with the committed marker after the conflicting reservation rolls back.
     *
     * @param current Encoded fingerprint of the retry, produced by [encode].
     * @param stored Encoded fingerprint read from the marker, or null if unavailable.
     * @return True only when the format and provider versions match and the encoded values differ.
     */
    fun isMismatch(
        current: String,
        stored: String?,
    ): Boolean {
        val versionPrefix = current.substringBefore(':') + ":"

        // Equal values always have the same encoding, so comparing the encoded text is sufficient.
        return stored != null && stored.startsWith(versionPrefix) && stored != current
    }
}
