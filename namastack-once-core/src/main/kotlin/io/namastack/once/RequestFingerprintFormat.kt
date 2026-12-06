package io.namastack.once

/**
 * Encodes and compares the fingerprint stored with a marker.
 *
 * The stored form is a positive decimal version, a colon, and a 64-character lowercase SHA-256 hash.
 *
 * Persisted markers depend on this format. Any change to it or to the hash computation must introduce
 * a new prefix, such as `v2/`, so that values in different formats are never compared.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal object RequestFingerprintFormat {
    /**
     * Creates the stored form before Once opens the reservation transaction.
     *
     * @param fingerprint Versioned value describing this invocation.
     * @return ASCII representation suitable for marker storage.
     * @throws java.nio.charset.CharacterCodingException if the value contains malformed UTF-16.
     */
    fun encode(fingerprint: RequestFingerprint): String {
        val hash = LengthPrefixedSha256.hash(fingerprint.value)
        return "${fingerprint.version}:$hash"
    }

    /**
     * Compares a retry with the committed marker after the conflicting reservation rolls back.
     *
     * @param current Stored form of the retry's fingerprint, produced by [encode].
     * @param stored Stored form read from the marker, or null if unavailable.
     * @return True only when the format and version match and the hashes differ.
     */
    fun isMismatch(
        current: String,
        stored: String?,
    ): Boolean {
        // The colon prevents version 1 from matching version 12.
        val versionPrefix = current.substringBefore(':') + ":"

        return stored != null && stored.startsWith(versionPrefix) && stored != current
    }
}
