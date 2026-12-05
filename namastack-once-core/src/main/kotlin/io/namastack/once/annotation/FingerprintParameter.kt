package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint

/**
 * Computes a request fingerprint from one annotated method argument.
 *
 * @param parameterIndex Position of the argument in the method signature.
 * @param provider Provider selected for the declared parameter type.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal class FingerprintParameter(
    private val parameterIndex: Int,
    private val provider: IdempotencyFingerprintProvider<Any?>,
) {
    /**
     * Applies the provider to the argument supplied by this invocation.
     *
     * @param arguments Arguments in method declaration order.
     * @return The computed value and the version of the provider that produced it.
     */
    fun computeFingerprint(arguments: Array<Any?>): RequestFingerprint {
        val subject = arguments[parameterIndex]
        return RequestFingerprint(
            value = provider.fingerprint(subject),
            version = provider.version(),
        )
    }
}
