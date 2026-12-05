package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider

/**
 * Selects the argument used to fingerprint an [Idempotent] invocation.
 *
 * At most one parameter per method may carry this annotation, including inherited declarations.
 * By default Spring selects an [IdempotencyFingerprintProvider] bean for the declared parameter type.
 *
 * @property providerBean Name of a Spring provider bean. Leave empty to select by parameter type.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class IdempotencyFingerprint(
    val providerBean: String = "",
)
