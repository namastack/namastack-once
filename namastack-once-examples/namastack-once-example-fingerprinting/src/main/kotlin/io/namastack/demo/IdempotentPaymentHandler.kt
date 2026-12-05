package io.namastack.demo

import io.namastack.once.IdempotencyResult
import io.namastack.once.annotation.IdempotencyFingerprint
import io.namastack.once.annotation.IdempotencyKey
import io.namastack.once.annotation.Idempotent
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class IdempotentPaymentHandler(private val ledger: PaymentLedger) {
    @Idempotent(scope = PAYMENT_SCOPE)
    fun record(
        @IdempotencyKey requestId: UUID,
        @IdempotencyFingerprint command: PaymentCommand,
    ): IdempotencyResult<UUID> = IdempotencyResult.executed(ledger.record(requestId, command))
}
