package io.namastack.demo

import java.util.Currency
import java.util.UUID

data class PaymentCommand(
    val amountMinor: Long,
    val currency: Currency,
    val traceId: UUID,
)
