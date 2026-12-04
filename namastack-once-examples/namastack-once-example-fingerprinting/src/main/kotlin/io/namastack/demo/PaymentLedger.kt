package io.namastack.demo

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.util.UUID

internal const val PAYMENT_SCOPE = "payment.record"

@Service
class PaymentLedger(private val jdbc: JdbcTemplate) {
    fun record(requestId: UUID, command: PaymentCommand): UUID {
        val paymentId = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO demo_payment (id, request_id, amount_minor, currency) VALUES (?, ?, ?, ?)",
            paymentId,
            requestId,
            command.amountMinor,
            command.currency.currencyCode,
        )
        return paymentId
    }
}
