package io.namastack.demo

import io.namastack.once.IdempotencyFingerprintProvider
import org.springframework.stereotype.Component

@Component
class PaymentFingerprintProvider : IdempotencyFingerprintProvider<PaymentCommand> {
    override fun fingerprint(subject: PaymentCommand): String = "${subject.currency.currencyCode}:${subject.amountMinor}"
}
