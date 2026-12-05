package io.namastack.demo

import io.namastack.once.IdempotencyFingerprintProvider
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.util.HexFormat

@Component
class PaymentFingerprintProvider : IdempotencyFingerprintProvider<PaymentCommand> {
    override fun fingerprint(subject: PaymentCommand): String {
        // Currency codes and integer amounts have stable representations. Trace IDs change on retries.
        val content = "${subject.currency.currencyCode}:${subject.amountMinor}"
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }
}
