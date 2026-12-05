package io.namastack.once

/**
 * Pairs the fingerprint of one invocation with the version of the computation that produced it.
 *
 * Once compares [value] when both invocations use the same [version]. A retry across provider
 * versions yields [IdempotencyResult.Duplicate]. The stored encoding, including the version,
 * may occupy up to 512 ASCII characters.
 *
 * @property value Stable string suitable for storage with the marker.
 * @property version Version of the computation that produced the value.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
@JvmRecord
data class RequestFingerprint(
    val value: String,
    val version: Int = 1,
)
