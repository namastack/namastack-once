package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import kotlin.reflect.KClass

/**
 * Selects an argument that contributes to the fingerprint of an [Idempotent] invocation.
 *
 * Up to 16 parameters per method may carry this annotation. Each supplies one versioned part of the
 * [io.namastack.once.RequestFingerprint], in method signature order. Change the version of an affected
 * provider when reordering annotated parameters or replacing one with another.
 *
 * The [IdempotencyFingerprintProvider] must be a Spring bean. By default, Spring selects it by the declared
 * parameter type. Set either [provider] or [providerBean] to select a specific one. A provider wrapped in
 * an interface-based proxy cannot be found by class and requires [providerBean].
 *
 * A null argument is passed to the provider, which maps it to a fingerprint value. Declare a nullable
 * subject type for parameters that accept null.
 *
 * Annotations on matching interface, superclass, and implementation methods are combined. Repeated
 * annotations on the same parameter must have equal attributes.
 *
 * @property provider Class of the Spring provider bean. The interface itself selects by parameter type.
 * @property providerBean Name of the Spring provider bean. Leave empty to select by class or parameter type.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class IdempotencyFingerprint(
    val provider: KClass<out IdempotencyFingerprintProvider<*>> = IdempotencyFingerprintProvider::class,
    val providerBean: String = "",
)
