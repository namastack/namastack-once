package io.namastack.once

import io.namastack.once.retention.DurationIdempotencyRetentionPolicy
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset.UTC
import java.util.Optional

class IdempotencyMarkerFactoryTest {
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00.123456789Z"), UTC)
    private val createdAt = Instant.parse("2026-01-01T00:00:00.123456Z")
    private val factory = IdempotencyMarkerFactory(IdempotencyKeyNormalizer(), clock)
    private val request = IdempotencyRequest.of("invoice.create", "ä/123")

    @Test
    fun `creates the complete marker at microsecond precision`() {
        val retention = DurationIdempotencyRetentionPolicy(Duration.ofDays(1).plusNanos(999))

        val marker = factory.create(request.withRetentionPolicy(retention).withFingerprint("a", 2))

        assertThat(marker).isEqualTo(
            IdempotencyMarker(
                keyHash = "a8ee7ac9b4ad3c16d67488f05481851d3c5166572716db8f522f79889a294f10",
                scope = "invoice.create",
                requestFingerprint = "2:72ff6b02949dad95006c343e3db3150090d3afb49f6bbdb92fdc17607997a85c",
                createdAt = createdAt,
                expiresAt = createdAt.plus(Duration.ofDays(1)),
            ),
        )
    }

    @Test
    fun `leaves expiry and fingerprint empty when the request supplies neither`() {
        val marker = factory.create(request)

        assertThat(marker.expiresAt).isNull()
        assertThat(marker.requestFingerprint).isNull()
    }

    @Test
    fun `rejects an expiry that does not remain after creation at microsecond precision`() {
        val invalid = request.withRetentionPolicy { _, createdAt -> Optional.of(createdAt.plusNanos(999)) }

        assertThatIllegalArgumentException()
            .isThrownBy { factory.create(invalid) }
            .withMessageContaining("Marker expiry must be after reservation time")
    }
}
