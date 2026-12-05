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

- Fingerprinting is opt-in per operation and works with annotated and
  programmatic APIs in Java and Kotlin.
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

An application-provided `IdempotencyFingerprintProvider<T>` computes the
fingerprint string for a subject. For example, an order provider can normalize
decimal amounts and hash the product, quantity and amount using an algorithm
chosen by the application. Once stores and compares the provider output and
its version. This makes equality explicit for each operation and requires the
application to keep the computation stable across deployments or bump the
provider version when it changes.

## Decision

Adopt option 3, application-computed fingerprints.

- An annotated method may mark one parameter with `@IdempotencyFingerprint`.
  Once resolves a Spring provider bean by parameter type or the explicit
  `providerBean` name. Multiple marked parameters fail method validation at startup.
- Each operation has one optional fingerprint value and one provider version
  (default `1`). A provider can select and normalize any fields of its subject.
  Programmatic callers can combine any inputs and pass the resulting value
  and version through `IdempotencyRequest.withFingerprint(value, version)`.
- Store the versioned provider output in a nullable `request_fingerprint`
  column or in the MongoDB marker. Once compares the opaque value directly.
- On a reservation conflict, read the marker after rollback if the invocation
  uses fingerprinting. Comparable fingerprints that differ produce `Mismatch`.
  Equal fingerprints, missing fingerprints or markers, and incompatible
  versions or formats produce `Duplicate`. Annotated `void`/`Unit` methods skip
  the body and return normally on a mismatch. The programmatic API exposes
  the outcome.

## Rationale

Providers let each operation define business equality independently of a
general-purpose serializer. The application can normalize values and choose
how to hash them while keeping its DTOs independent of Once.

## Consequences

Changing which fields contribute or how the provider computes the fingerprint
requires a version bump. During a version transition, requests across versions
are deduplicated without a content comparison. Since Once persists the returned
string, the provider must keep raw request data out of its output. Declarations
that use neither fingerprinting nor result storage keep the single-insert path.

## Persisted format

Once writes `v1/<version>:<value>`, where the version is a signed decimal JVM
`Int` and the value is the unpadded Base64url encoding of the fingerprint's
UTF-8 bytes. For example, `"a"` at version 1 produces `v1/1:YQ`. An empty
string is a supplied fingerprint. An operation without a fingerprint leaves
the SQL column null or the MongoDB field `requestFingerprint` absent.

The complete encoding is limited to 512 ASCII characters across all backends.
Once rejects longer values before reserving a marker. Readers compare canonical
encodings with the same provider version.
