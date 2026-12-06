package io.namastack.once

/**
 * Computes a request fingerprint for [IdempotencyRequest.withFingerprint].
 *
 * The provider chooses which fields define equality and how to normalize them. Once stores a hash of
 * the returned string with [version] and compares values produced by the same version.
 *
 * @param T Type of the fingerprinted subject. Use a nullable type if the subject can be null.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
fun interface IdempotencyFingerprintProvider<T> {
    /**
     * Computes the fingerprint before Once reserves the marker.
     *
     * @param subject Input supplied by the caller.
     * @return Stable, non-null string of any length. Equivalent inputs must produce the same value. Map a null
     * subject to a value of your choice, distinct from other values if null is a different request.
     */
    fun fingerprint(subject: T): String

    /**
     * Identifies the computation used by [fingerprint].
     *
     * Change the version when the selected fields or normalization rules change.
     *
     * @return Provider version stored with the fingerprint, at least 1. Defaults to 1.
     */
    fun version(): Int = 1
}
