package io.namastack.once

/**
 * Computes a request fingerprint from the argument selected by an idempotent method.
 *
 * The provider chooses which fields define equality and how to normalize them. Once stores
 * the returned string with [version] and compares values produced by the same version.
 *
 * @param T Declared type of the annotated parameter.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
fun interface IdempotencyFingerprintProvider<T> {
    /**
     * Computes the fingerprint before Once reserves the marker.
     *
     * @param subject Argument supplied for the annotated parameter.
     * @return Stable string suitable for persistence. Equivalent inputs must produce the same value.
     */
    fun fingerprint(subject: T): String

    /**
     * Identifies the computation used by [fingerprint].
     *
     * Change the version when the selected fields or normalization rules change.
     *
     * @return Provider version stored with the fingerprint. Defaults to 1.
     */
    fun version(): Int = 1
}
