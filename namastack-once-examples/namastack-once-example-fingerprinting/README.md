# Request fingerprinting with Namastack Once

This Kotlin application records payments in H2. It treats the amount in minor units and the
ISO currency code as the content of a payment. A retry can carry a new trace ID and still
describe the same payment.

Run from this directory against the source checkout with JDK 17 or later.

```bash
./gradlew bootRun -PonceSource=../..
./gradlew test -PonceSource=../..
```

The runner submits three calls with the same request ID and the scope `payment.record`.

| Call | Payment | Outcome |
| --- | --- | --- |
| Original | EUR 12.50 | `Executed` with the new payment ID |
| Retry with a new trace ID | EUR 12.50 | `Duplicate` |
| Retry with a changed amount | EUR 15.00 | `Mismatch` |

Only the first call writes a payment. The marker and payment row commit in the same transaction.

## Define what counts as a retry

The provider returns `EUR:1250` for EUR 12.50. It uses the ISO currency code and the
integer amount in minor units. Omitting the trace ID means the same payment can be retried
with a new trace ID. Once hashes the value and stores the digest with the provider version,
which defaults to `1`. Bump the version when changing which fields are compared or how they
are encoded. A retry against a marker from a different version yields `Duplicate` and skips
the payment. [PaymentFingerprintProvider.kt](src/main/kotlin/io/namastack/demo/PaymentFingerprintProvider.kt)

## Record the payment

Pass the command and its provider to `withFingerprint`. The callback runs only for a new
payment and returns its ID. [ProgrammaticPaymentHandler.kt](src/main/kotlin/io/namastack/demo/ProgrammaticPaymentHandler.kt)

```kotlin
val request = IdempotencyRequest.of(PAYMENT_SCOPE, requestId)
    .withFingerprint(command, provider)

return once.execute(request) { ledger.record(requestId, command) }
```
