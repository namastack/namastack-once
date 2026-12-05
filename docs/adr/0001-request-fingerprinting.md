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
chosen by the application. Once stores and compares a hash of the provider
output and its version. This makes equality explicit for each operation and requires the
application to keep the computation stable across deployments or bump the
provider version when it changes.

## Decision

Adopt option 3, application-computed fingerprints.

- An annotated method may mark several parameters with `@IdempotencyFingerprint`.
  Each supplies one part, in method signature order. Once resolves an existing
  Spring provider bean by parameter type, the `provider` class or the
  `providerBean` name. Marks on matching interface, superclass and implementation
  methods are combined. Invalid declarations fail at startup.
- Each operation has one optional fingerprint with ordered parts. Every
  part has a value and its own version (default `1`). A provider can select and
  normalize any fields of its subject. A null subject is passed to the provider,
  which maps it to a non-null value. A provider returning null fails the
  invocation before the marker is reserved.
  Programmatic callers pass a single part to `IdempotencyRequest.withFingerprint`
  or combine several with `RequestFingerprint.builder()`.
- Store the part versions and one SHA-256 hash over all values in a nullable
  `request_fingerprint` column or in the MongoDB marker.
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
requires a version bump, as does reordering parts or replacing one part with
another. During a version transition, requests across versions are deduplicated
without a content comparison. A single hash covers all parts, so a version
change in one part suspends the comparison of the others as well.

Once persists only a hash of the values. The hash is unsalted, so short or
predictable values can still be guessed from it. Declarations that use neither
fingerprinting nor result storage keep the single-insert path.

## Persisted format

Once writes `<version>,<version>,...:<hash>`. The versions are positive decimal
JVM `Int` values in part order, and every version is listed. The hash is the
lowercase hexadecimal SHA-256 digest over all values in the same order. Each
value contributes its four-byte big-endian UTF-8 length followed by its UTF-8
bytes, as in the identity hash. For example, `"a"` at version 1 produces:

```
1:72ff6b02949dad95006c343e3db3150090d3afb49f6bbdb92fdc17607997a85c
```

An empty string is a supplied value. An operation without a fingerprint leaves
the SQL column null or the MongoDB field `requestFingerprint` absent.

Values can have any length. The stored form fits a `VARCHAR(255)` column.
Readers compare hashes only when the version lists are equal.
