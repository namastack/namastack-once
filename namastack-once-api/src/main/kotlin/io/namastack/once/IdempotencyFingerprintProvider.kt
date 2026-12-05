package io.namastack.once

/**
 * Computes one part of a request fingerprint from an invocation input.
 *
 * The provider chooses which fields define equality and how to normalize them. Once stores a hash of
 * the returned string with [version] and compares values produced by the same version. Annotated
 * methods apply the provider to the selected argument. Programmatic callers pass it to
 * [IdempotencyRequest.withFingerprint] or [RequestFingerprint.Builder.add].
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
     * @param subject Annotated argument or input supplied by a programmatic caller, null if the caller passes null.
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
