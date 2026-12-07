package io.namastack.once

import io.namastack.once.IdempotencyResult.Duplicate
import io.namastack.once.IdempotencyResult.Executed
import io.namastack.once.IdempotencyResult.Mismatch
import io.namastack.once.instrumentation.OnceInstrumentation
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.function.Supplier

/**
 * Executes application actions and reserves their identities in the same local transaction.
 *
 * Programmatic calls and annotated methods share this execution lifecycle. A successful reservation
 * permits the action to run. A conflict rolls back the reservation before Once compares any supplied
 * fingerprint. Action failures roll back the transaction before propagating to the caller.
 *
 * The service never retries application actions or removes markers after an uncertain commit.
 * Business writes must participate in the selected transaction; remote effects are outside it.
 * Auto-configuration or application configuration supplies the key conversion and clock dependencies.
 *
 * @param transactionManager Local transaction manager matching the repository.
 * @param repository Fixed marker repository used by this instance.
 * @param keyNormalizer Converts application keys into stable string representations.
 * @param instrumentation Observes the full execution through transaction completion.
 * @param clock Supplies the reservation time used to calculate cleanup eligibility.
 *
 * @author Roland Beisel
 * @since 0.1.0
 */
class DefaultIdempotencyOperations
    @JvmOverloads
    constructor(
        transactionManager: PlatformTransactionManager,
        internal val repository: IdempotencyMarkerRepository,
        keyNormalizer: IdempotencyKeyNormalizer,
        clock: Clock,
        private val instrumentation: OnceInstrumentation = OnceInstrumentation.NOOP,
    ) : IdempotencyOperations {
        private val transactionTemplate = TransactionTemplate(transactionManager)
        private val markerFactory = IdempotencyMarkerFactory(keyNormalizer, clock)

        /**
         * Executes an action after reserving its identity, or skips an already handled identity.
         *
         * Owns a new transaction and returns only after it completes. Existing transactions, including
         * nested Once calls and transaction completion callbacks, are rejected before reservation.
         *
         * @param T Type of the newly computed business value.
         * @param request Invocation identity, retention policy, and optional request fingerprint.
         * @param action Synchronous application work returning a business value, which may be null.
         * @return The business value wrapped in [Executed], or a skipped [Duplicate] or [Mismatch] outcome.
         * @throws IllegalArgumentException if key conversion or retention is invalid.
         * @throws IllegalStateException if a transaction is already active or ownership checks fail.
         */
        override fun <T> execute(
            request: IdempotencyRequest,
            action: Supplier<T>,
        ): IdempotencyResult<T> =
            instrumentation.execute(request.scope) {
                check(!TransactionSynchronizationManager.isActualTransactionActive()) {
                    "Once must own its transaction; invoke it outside a transaction or use NOT_SUPPORTED"
                }

                val marker = markerFactory.create(request)
                val result = executeInTransaction(request, marker, action)

                detectMismatch(result, marker)
            }

        private fun <T> executeInTransaction(
            request: IdempotencyRequest,
            marker: IdempotencyMarker,
            action: Supplier<T>,
        ): IdempotencyResult<T> =
            try {
                transactionTemplate.execute { status ->
                    validateOwnedTransaction(status)
                    reserveAndExecute(request, marker, status, action)
                }
            } catch (failure: IdempotencyActionFailure) {
                throw failure.original
            }

        private fun validateOwnedTransaction(status: TransactionStatus) {
            check(status.isNewTransaction) { "Once must own a new transaction; joining transactions is unsupported" }
            check(!status.isRollbackOnly && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
                "Once requires a writable transaction that can commit"
            }
            check(
                TransactionSynchronizationManager.isActualTransactionActive() &&
                    TransactionSynchronizationManager.hasResource(repository.transactionResourceKey),
            ) { "The selected transaction manager did not bind the expected database resource" }
        }

        private fun <T> reserveAndExecute(
            request: IdempotencyRequest,
            marker: IdempotencyMarker,
            status: TransactionStatus,
            action: Supplier<T>,
        ): IdempotencyResult<T> {
            try {
                if (!repository.reserve(marker)) {
                    status.setRollbackOnly()
                    val context = IdempotencyDuplicateContext(request.scope, request.key, marker.keyHash)

                    return Duplicate(context)
                }

                return Executed(action.get())
            } catch (failure: Throwable) {
                if (failure is RuntimeException || failure is Error) throw failure
                throw IdempotencyActionFailure(failure)
            }
        }

        private fun <T> detectMismatch(
            result: IdempotencyResult<T>,
            marker: IdempotencyMarker,
        ): IdempotencyResult<T> {
            if (result !is Duplicate || marker.requestFingerprint == null) return result

            // A uniqueness violation can poison the transaction. Read only once rollback has completed.
            val storedFingerprint = repository.findRequestFingerprint(marker.keyHash)
            val mismatch = RequestFingerprintFormat.isMismatch(marker.requestFingerprint, storedFingerprint)

            return if (mismatch) Mismatch(result.context) else result
        }

        override fun executeWithoutResult(
            request: IdempotencyRequest,
            action: Runnable,
        ): IdempotencyResult<Void?> =
            execute(request) {
                action.run()
                null
            }
    }
