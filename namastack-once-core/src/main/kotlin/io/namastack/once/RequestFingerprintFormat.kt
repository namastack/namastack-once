package io.namastack.once

/**
 * Encodes and compares the fingerprint stored with a marker.
 *
 * The stored form is `<version>,<version>,...:<hash>`, for example `1,3:` followed by 64 hexadecimal
 * characters. It lists the version of every part, followed by one SHA-256 digest over all values in
 * order. With at most 16 parts it occupies up to 240 ASCII characters.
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
     * @param fingerprint Versioned parts describing this invocation.
     * @return ASCII representation suitable for marker storage.
     */
    fun encode(fingerprint: RequestFingerprint): String {
        val versions = fingerprint.parts.joinToString(",") { it.version.toString() }
        val valuesHash = LengthPrefixedSha256.hash(fingerprint.parts.map { it.value })

        return "$versions:$valuesHash"
    }

    /**
     * Compares a retry with the committed marker after the conflicting reservation rolls back.
     *
     * @param current Stored form of the retry's fingerprint, produced by [encode].
     * @param stored Stored form read from the marker, or null if unavailable.
     * @return True only when the format and all part versions match and the hashes differ.
     */
    fun isMismatch(
        current: String,
        stored: String?,
    ): Boolean {
        // The colon prevents version 1 from matching version 12 or a longer version list.
        val versionPrefix = current.substringBefore(':') + ":"

        return stored != null && stored.startsWith(versionPrefix) && stored != current
    }
}
