package io.namastack.once

import io.namastack.once.retention.IdempotencyRetentionContext
import java.time.Clock
import java.time.Instant

/**
 * Creates the complete marker for one invocation before Once opens its transaction.
 *
 * The same marker supplies the reservation and, after a conflict, the fingerprint comparison.
 *
 * @param keyNormalizer Converts application keys into stable string representations.
 * @param clock Supplies the reservation time used to calculate cleanup eligibility.
 *
 * @author Aleksander Zamojski
 * @since 0.2.0
 */
internal class IdempotencyMarkerFactory(
    private val keyNormalizer: IdempotencyKeyNormalizer,
    private val clock: Clock,
) {
    private val keyHasher = IdempotencyKeyHasher()

    /**
     * Hashes the identity, encodes the optional fingerprint, and calculates the retention window.
     *
     * @param request Invocation identity, retention policy, and optional request fingerprint.
     * @return Marker ready for reservation, with timestamps at microsecond precision.
     * @throws IllegalArgumentException if the key or retention is invalid, or the encoded fingerprint is too long.
     * @throws org.springframework.core.convert.ConversionException if a registered key converter fails.
     * @throws java.nio.charset.CharacterCodingException if the fingerprint cannot be encoded as UTF-8.
     */
    fun create(request: IdempotencyRequest): IdempotencyMarker {
        val normalizedKey = keyNormalizer.normalize(request.key)
        val keyHash = keyHasher.hash(request.scope, normalizedKey)
        val requestFingerprint = request.fingerprint?.let(RequestFingerprintCodec::encode)
        val createdAt = clock.instant().toMarkerPrecision()

        return IdempotencyMarker(
            keyHash = keyHash,
            scope = request.scope,
            requestFingerprint = requestFingerprint,
            createdAt = createdAt,
            expiresAt = calculateExpiry(request, createdAt),
        )
    }

    private fun calculateExpiry(
        request: IdempotencyRequest,
        createdAt: Instant,
    ): Instant? {
        val expiresAt =
            request.retentionPolicy
                .calculateExpiry(IdempotencyRetentionContext(request.scope), createdAt)
                .orElse(null)
                ?.toMarkerPrecision()

        require(expiresAt == null || expiresAt.isAfter(createdAt)) {
            "Marker expiry must be after reservation time at microsecond precision"
        }

        return expiresAt
    }
}
