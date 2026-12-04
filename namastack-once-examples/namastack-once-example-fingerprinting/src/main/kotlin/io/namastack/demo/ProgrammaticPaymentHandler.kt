package io.namastack.demo

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.IdempotencyOperations
import io.namastack.once.IdempotencyRequest
import io.namastack.once.IdempotencyResult
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ProgrammaticPaymentHandler(
    private val once: IdempotencyOperations,
    private val provider: IdempotencyFingerprintProvider<PaymentCommand>,
    private val ledger: PaymentLedger,
) {
    fun record(requestId: UUID, command: PaymentCommand): IdempotencyResult<UUID> {
        val request = IdempotencyRequest.of(PAYMENT_SCOPE, requestId)
            .withFingerprint(provider.fingerprint(command), provider.version())

        return once.execute(request) { ledger.record(requestId, command) }
    }
}
