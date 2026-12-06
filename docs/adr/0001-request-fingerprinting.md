# ADR-0001: Request Fingerprinting

- **Status:** Accepted
- **Date:** 2026-11-20
- **Decision owner:** @Alek96
- **Discussion:** —
- **Supersedes:** None

## Context

Once reserves a marker by scope and idempotency key before running the action.
A second invocation with the same identity is skipped. Request fingerprinting
lets callers distinguish a retry from reuse of that key for different content.

## Requirements and Constraints

- Programmatic callers in Java and Kotlin can opt in per operation.
- A fingerprint is computed from the invocation inputs before the action runs.
  The application can combine multiple business fields into one fingerprint.
- A reused key with different comparable content has a distinct outcome.
  Fingerprint storage must work in every supported SQL dialect and MongoDB.

## Considered Options

### Option 1: Compare the key only

Once identifies an invocation by its scope and idempotency key. For example,
if a client retries an order with the same key but a different quantity, Once
skips the action and returns `Duplicate`. This keeps the current API and
single-insert path. Applications that need to detect changed content must
perform that check themselves.

### Option 2: Fingerprint serialized arguments

The application selects whole arguments or individual fields through SpEL or
DTO annotations. Once serializes and hashes the selected values. For example,
an order operation could select the product and quantity while ignoring the
request timestamp. This avoids custom provider code, but comparison depends on
the serialized form. Business-equivalent values can produce different
fingerprints when decimal scale, collection order or serializer configuration
differs.

### Option 3: Use application-computed fingerprints (accepted)

The caller supplies a stable value representing the business fields that matter
for the operation. For example, a payment fingerprint can include the normalized
currency and amount while ignoring a trace ID.

## Decision

Programmatic callers use `IdempotencyRequest.withFingerprint(value, version)`.
The version defaults to 1. Callers can also pass a subject and an
`IdempotencyFingerprintProvider<T>` directly to reuse a computation and its
version. Annotated methods use their scope and key alone.

```kotlin
val request = IdempotencyRequest.of("payment.capture", command.requestId)
    .withFingerprint("${command.currency.currencyCode}:${command.amountInCents}")

val result = once.execute(request) { capture(command) }
```

Once stores the version and a hash of the value with the marker. After a
reservation conflict rolls back, a fingerprinted retry reads the marker.
Different hashes at the same version produce `Mismatch`. Equal hashes, missing
fingerprints or markers, and incompatible versions or formats produce
`Duplicate`. Both outcomes skip the action.

## Consequences

The application defines business equality and changes the version when it changes
the selected fields or their normalization. During a version transition, requests
across versions are deduplicated without a content comparison. Key-only requests
keep the single-insert path.

The hash is unsalted, so short or predictable values can still be guessed.

## Persisted format

Once writes `<version>:<hash>`. The version is a positive decimal JVM `Int`.
The lowercase SHA-256 digest covers the four-byte big-endian byte length
followed by the strict UTF-8 bytes of the value. For example, `"a"` at version 1 produces:

```
1:72ff6b02949dad95006c343e3db3150090d3afb49f6bbdb92fdc17607997a85c
```

An empty string is a supplied value. The stored form takes at most 75 ASCII
characters and fits the existing column. An operation without a fingerprint
leaves the SQL column null or the MongoDB field `requestFingerprint` absent.
