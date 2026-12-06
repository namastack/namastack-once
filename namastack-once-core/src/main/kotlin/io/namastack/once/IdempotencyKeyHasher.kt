package io.namastack.once

/**
 * Computes the stable database identity from an application scope and normalized key.
 *
 * Each UTF-8 component is preceded by its four-byte big-endian byte length. This prevents component
 * boundaries from becoming ambiguous, even when either value contains delimiters. The encoding and
 * lowercase SHA-256 representation must remain stable across releases.
 *
 * @author Roland Beisel
 * @since 0.1.0
 */
class IdempotencyKeyHasher {
    /**
     * Hashes the scope and normalized key without trimming or changing either component.
     *
     * @param scope Stable namespace in which invocation keys are unique.
     * @param key Canonical application key produced by the key normalizer.
     * @return The 64-character lowercase hexadecimal SHA-256 identity.
     * @throws java.nio.charset.CharacterCodingException if the scope or normalized key contains malformed UTF-16.
     */
    fun hash(
        scope: String,
        key: String,
    ): String = LengthPrefixedSha256.hash(scope, key)
}
