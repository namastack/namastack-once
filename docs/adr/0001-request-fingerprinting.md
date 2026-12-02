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
  It can cover selected content across several arguments.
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

- Annotated methods opt in by marking contributing parameters with
  `@IdempotencyFingerprint`. Once resolves each provider by parameter type,
  explicit class or Spring bean name and collects the outputs in parameter
  order. Programmatic callers supply the same ordered fingerprint parts through
  `IdempotencyRequest`.
- Each part contains the application-computed fingerprint and provider version
  (default `1`). Once treats the fingerprint strings as opaque and uses an
  unambiguous representation of the ordered parts and versions for storage
  and comparison. There is no additional hashing step in Once.
- Store the versioned fingerprint in a nullable `request_fingerprint` column
  in every supported SQL dialect and in a MongoDB marker field.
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

Changing the fingerprint computation or the order of fingerprinted parameters
requires a version bump. During a version transition, requests across versions
are deduplicated without a content comparison. Since Once persists the returned
string, the provider must keep raw request data out of its output. Declarations
that use neither fingerprinting nor result storage keep the single-insert path.

## Follow-up Work

- Define the persisted format for ordered fingerprint parts and provider versions.
