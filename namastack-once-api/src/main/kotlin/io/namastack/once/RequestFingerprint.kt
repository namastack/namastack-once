package io.namastack.once

/**
 * Identifies the content of a programmatic request.
 *
 * Once compares the stored hashes when a retry and the original request use the same [version].
 * Change the version when the application changes which fields it includes or how it normalizes them.
 *
 * @property value Stable application-computed representation of the request content.
 * @property version Positive version of the computation that produced [value]. Defaults to 1.
 * @throws IllegalArgumentException if the version is less than 1.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
@JvmRecord
data class RequestFingerprint(
    val value: String,
    val version: Int = 1,
) {
    init {
        require(version >= 1) { "Request fingerprint version must be at least 1" }
    }
}
