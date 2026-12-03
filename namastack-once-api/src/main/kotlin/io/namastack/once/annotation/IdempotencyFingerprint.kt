package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import kotlin.reflect.KClass

/**
 * Selects the argument used to fingerprint an [Idempotent] invocation.
 *
 * At most one parameter per method may carry this annotation, including inherited declarations.
 * By default Spring selects an [IdempotencyFingerprintProvider] bean for the declared parameter type.
 *
 * @property provider Explicit provider class, resolved as a bean or constructed by Spring.
 * @property providerBean Explicit provider bean name. Use the name to select a provider exposed
 * through a JDK interface proxy. Choose either a class or a name.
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
