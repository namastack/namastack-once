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

| Call | API | Payment | Outcome |
| --- | --- | --- | --- |
| Original | Annotated | EUR 12.50 | `Executed` with the new payment ID |
| Retry with a new trace ID | Programmatic | EUR 12.50 | `Duplicate` |
| Retry with a changed amount | Annotated | EUR 15.00 | `Mismatch` |

Only the first call writes a payment. The marker and payment row commit in the same transaction.

## Define what counts as a retry

The provider encodes EUR 12.50 as `EUR:1250` and returns its SHA-256 hex digest.
The trace ID is absent from that input. Once stores the digest with the provider version,
which defaults to `1`. Bump the version when changing the fields or their encoding.
A request that encounters an existing marker from another version returns `Duplicate`
and skips the payment. [PaymentFingerprintProvider.kt](src/main/kotlin/io/namastack/demo/PaymentFingerprintProvider.kt)

## Use the annotation or the programmatic API

On an `@Idempotent` method, mark the request ID with `@IdempotencyKey` and one
`PaymentCommand` parameter with `@IdempotencyFingerprint`. Spring selects the provider
bean by its `IdempotencyFingerprintProvider<PaymentCommand>` type. The method body
records the payment and wraps its ID with `IdempotencyResult.executed(...)`.
[IdempotentPaymentHandler.kt](src/main/kotlin/io/namastack/demo/IdempotentPaymentHandler.kt)

To select that provider by name, use `@IdempotencyFingerprint(providerBean = "paymentFingerprintProvider")`.

Programmatic code supplies the same scope, request ID, and versioned fingerprint.
The callback returns the payment ID directly. [ProgrammaticPaymentHandler.kt](src/main/kotlin/io/namastack/demo/ProgrammaticPaymentHandler.kt)

```kotlin
val request = IdempotencyRequest.of(PAYMENT_SCOPE, requestId)
    .withFingerprint(provider.fingerprint(command), provider.version())

return once.execute(request) { ledger.record(requestId, command) }
```

Both APIs return `IdempotencyResult<UUID>`. The runner uses
`fold(onExecuted, onDuplicate, onMismatch)` to print the three outcomes.
[DemoApplication.kt](src/main/kotlin/io/namastack/demo/DemoApplication.kt)
