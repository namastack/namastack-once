package io.namastack.once.query

/**
 * Provides the reservation INSERT and fingerprint SELECT shared by all supported databases.
 *
 * Cleanup syntax is supplied by database-specific implementations so row limits are enforced by
 * the database rather than by selecting identities and deleting them individually in application code.
 *
 * @param tableName Resolved marker table reference from trusted application configuration.
 *
 * @author Roland Beisel
 * @since 0.1.0
 */
internal abstract class DefaultJdbcOnceMarkerQueries(
    protected val tableName: String,
) : JdbcOnceMarkerQueries {
    override val insertMarker: String =
        """
        INSERT INTO $tableName (idempotency_hash, scope, created_at, expires_at, request_fingerprint)
        VALUES (:keyHash, :scope, :createdAt, :expiresAt, :requestFingerprint)
        """.trimIndent()

    override val selectRequestFingerprint: String =
        "SELECT request_fingerprint FROM $tableName WHERE idempotency_hash = :keyHash"
}
