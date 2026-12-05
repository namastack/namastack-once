package io.namastack.once

/**
 * Identifies the content of one invocation through one or more versioned parts.
 *
 * Once stores the part versions with a single hash over all values, in order. A retry with different
 * content yields [IdempotencyResult.Mismatch] only when both invocations use the same list of versions.
 * Otherwise it yields [IdempotencyResult.Duplicate].
 *
 * @property parts Between 1 and 16 parts in the order in which they were added. The list is immutable.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
class RequestFingerprint private constructor(
    @get:JvmName("parts")
    val parts: List<Part>,
) {
    /**
     * Compares the parts, including their order and versions.
     *
     * @param other Object to compare with this fingerprint.
     * @return True when the other object is a fingerprint with equal parts.
     */
    override fun equals(other: Any?): Boolean = other is RequestFingerprint && parts == other.parts

    /**
     * Derives the hash code from the parts.
     *
     * @return Hash code consistent with [equals].
     */
    override fun hashCode(): Int = parts.hashCode()

    /**
     * Describes the parts, including their original values.
     *
     * @return Text representation for debugging, potentially containing sensitive values.
     */
    override fun toString(): String = "RequestFingerprint(parts=$parts)"

    /**
     * Pairs one fingerprint value with the version of the computation that produced it.
     *
     * @property value Stable string of any length. Equivalent requests must supply the same value.
     * @property version Version of the computation, at least 1.
     * @throws IllegalArgumentException if the version is less than 1.
     *
     * @author Aleksander Zamojski
     * @since 0.2.0
     */
    @JvmRecord
    data class Part(
        val value: String,
        val version: Int,
    ) {
        init {
            require(version >= 1) { "Request fingerprint version must be at least 1" }
        }
    }

    /**
     * Collects the parts of a [RequestFingerprint] in order.
     *
     * The position of a part contributes to the comparison. Change the version of an affected part when
     * reordering parts or replacing one part with another. Otherwise, retries of earlier requests can
     * yield [IdempotencyResult.Mismatch].
     *
     * @author Aleksander Zamojski
     * @since 0.2.0
     */
    class Builder internal constructor() {
        private val parts = mutableListOf<Part>()

        /**
         * Adds an application-computed value.
         *
         * @param value Stable string of any length.
         * @param version Version of the computation, at least 1. Defaults to 1.
         * @return This builder.
         * @throws IllegalArgumentException if the version is less than 1.
         */
        @JvmOverloads
        fun add(
            value: String,
            version: Int = 1,
        ): Builder = apply { parts.add(Part(value, version)) }

        /**
         * Adds the value computed by a provider together with the provider's version.
         *
         * @param T Type of the fingerprinted subject.
         * @param subject Input passed to the provider immediately.
         * @param provider Computes the value and supplies its version.
         * @return This builder.
         * @throws IllegalArgumentException if the provider returns null or its version is less than 1.
         */
        fun <T> add(
            subject: T,
            provider: IdempotencyFingerprintProvider<in T>,
        ): Builder {
            // Java providers can return null despite the non-null return type.
            val value: String? = provider.fingerprint(subject)
            requireNotNull(value) { "Fingerprint provider ${provider.javaClass.name} must not return null" }

            return add(value, provider.version())
        }

        /**
         * Creates a fingerprint that is independent of later changes to this builder.
         *
         * @return Immutable fingerprint with the parts added so far.
         * @throws IllegalArgumentException if there are no parts or more than 16 parts.
         */
        fun build(): RequestFingerprint {
            require(parts.size in 1..MAX_PARTS) { "Request fingerprint must have between 1 and $MAX_PARTS parts" }

            return RequestFingerprint(java.util.List.copyOf(parts))
        }
    }

    companion object {
        private const val MAX_PARTS = 16

        /**
         * Starts a fingerprint without any parts.
         *
         * @return A new builder.
         */
        @JvmStatic
        fun builder(): Builder = Builder()
    }
}
