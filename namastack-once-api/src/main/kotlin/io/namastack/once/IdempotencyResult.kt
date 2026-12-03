package io.namastack.once

import java.util.function.Function

/**
 * Normal outcome of a protected invocation; execution failures are propagated as exceptions.
 *
 * No previous value is available for a duplicate. Once returns [Executed] after committing its
 * transaction. Use [fold] from Java or an exhaustive `when` expression from Kotlin.
 *
 * @param T Type of the business value carried by an executed result.
 *
 * @author Roland Beisel
 * @since 0.1.0
 */
sealed interface IdempotencyResult<T> {
    /**
     * Reports whether this outcome is [Executed].
     *
     * Results returned by Once follow transaction completion. Constructing this wrapper in an
     * annotated method does not itself commit the transaction.
     *
     * @return True for [Executed], false for [Duplicate] and [Mismatch].
     */
    fun wasExecuted(): Boolean = this is Executed

    /**
     * Maps this outcome to an application-specific response.
     *
     * @param R Type of the mapped response.
     * @param onExecuted Maps the value returned by the action.
     * @param onDuplicate Maps the context of a duplicate invocation.
     * @param onMismatch Maps the context of a fingerprint mismatch.
     * @return The value produced by the function for this outcome.
     * @since 0.2.0
     */
    fun <R> fold(
        onExecuted: Function<in T, out R>,
        onDuplicate: Function<in IdempotencyDuplicateContext, out R>,
        onMismatch: Function<in IdempotencyDuplicateContext, out R>,
    ): R =
        when (this) {
            is Executed -> onExecuted.apply(value)
            is Duplicate -> onDuplicate.apply(context)
            is Mismatch -> onMismatch.apply(context)
        }

    /**
     * The new business value. Once returns this outcome after committing the action and marker.
     *
     * @param T Type of the newly computed business value.
     * @property value The newly computed value, never a replay of an earlier invocation.
     *
     * @author Roland Beisel
     * @since 0.1.0
     */
    @JvmRecord
    data class Executed<T>(
        val value: T,
    ) : IdempotencyResult<T>

    /**
     * A skipped invocation for an identity already reserved by another call.
     *
     * Once returns this outcome when fingerprints match or comparison is unavailable. This includes
     * a marker removed by cleanup between the failed reservation and the fingerprint read.
     *
     * @param T Business value type shared with the corresponding executed result.
     * @property context Identity metadata for an application-specific duplicate decision.
     *
     * @author Roland Beisel
     * @since 0.1.0
     */
    @JvmRecord
    data class Duplicate<T>(
        val context: IdempotencyDuplicateContext,
    ) : IdempotencyResult<T>

    /**
     * A skipped invocation whose fingerprint differs from the stored value for the same provider version.
     *
     * @param T Business value type shared with the corresponding executed result.
     * @property context Scope, key, and key hash of the current invocation.
     *
     * @author Roland Beisel
     * @since 0.2.0
     */
    @JvmRecord
    data class Mismatch<T>(
        val context: IdempotencyDuplicateContext,
    ) : IdempotencyResult<T>

    companion object {
        /**
         * Wraps the value produced by the current application action.
         *
         * Annotated methods return this wrapper; the annotation adapter validates it before commit.
         * Programmatic callbacks return the business value directly. Creating this wrapper does
         * not reserve an identity or certify a database commit by itself.
         *
         * @param T Type of the newly computed business value.
         * @param value Newly computed business value, which may be null.
         * @return An executed outcome carrying the supplied value.
         */
        @JvmStatic
        fun <T> executed(value: T): Executed<T> = Executed(value)

        /**
         * Completes an annotated method that has no business value to return.
         *
         * Java callers can return this wrapper from an `IdempotencyResult<Void>` method without
         * supplying an explicit null argument. The wrapper does not commit the transaction; Once
         * commits after the annotated method returns.
         *
         * @return An executed outcome with a null Void value.
         */
        @JvmStatic
        fun executed(): Executed<Void?> = Executed(null)
    }
}
