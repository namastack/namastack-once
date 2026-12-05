package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint

/**
 * Computes one part of a request fingerprint from an annotated method argument.
 *
 * @param parameterIndex Position of the argument in the method signature.
 * @param provider Provider selected for the annotated parameter.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal class FingerprintParameter(
    private val parameterIndex: Int,
    private val provider: IdempotencyFingerprintProvider<Any?>,
) {
    /**
     * Reads the provider version without computing a fingerprint.
     *
     * @return Version declared by the provider.
     */
    fun providerVersion(): Int = provider.version()

    /**
     * Applies the provider to the argument supplied by this invocation.
     *
     * @param builder Receives the computed value and the provider's version as its next part.
     * @param arguments Arguments in method declaration order.
     * @throws IllegalArgumentException if the provider returns null.
     */
    fun addPart(
        builder: RequestFingerprint.Builder,
        arguments: Array<Any?>,
    ) {
        builder.add(arguments[parameterIndex], provider)
    }
}
