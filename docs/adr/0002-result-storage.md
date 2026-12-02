# ADR-0002: Result Storage

- **Status:** Accepted
- **Date:** 2026-11-30
- **Decision owner:** @Alek96
- **Discussion:** —
- **Supersedes:** —

## Context

On a retry, Once skips the action and returns `Duplicate`. Callers that need
the original value, such as a resource ID or a reply, currently have to
reconstruct it from application data.

## Considered Options

### Option 1: Application lookup

The caller loads the result from business data after receiving `Duplicate`.
This requires no result storage in Once, but each operation needs a lookup
and the original value may no longer be recoverable.

### Option 2: Store a projection and expose it on Duplicate

A mapper selects the stored value from the action's result. The caller reads
and deserializes that value on demand. This lets the original and stored values
have different types, at the cost of a mapper API and reconstruction in the
duplicate branch.

### Option 3: Store and replay the returned value (accepted)

The application returns the structure it wants to replay, such as an order ID
or an object containing HTTP status, headers and body. Once serializes that
value and returns it as a typed `Replayed<T>` on retry.

## Decision

- Result storage is opt-in for annotated and programmatic operations that
  return a value. The application builds the result in ordinary application
  code. `Executed<T>` and `Replayed<T>` carry the same declared value type.
- Once provides a replaceable JSON serializer backed by the application's
  Jackson configuration when available. The serializer encodes values to
  `ByteArray` and decodes bytes into the requested type. Applications can
  supply another format or apply compression. The API module has no
  serialization-library dependency.
- Store the bytes in a nullable binary column on the SQL marker or a binary
  field on the MongoDB marker. Once updates the reserved marker after the action
  returns, in the same transaction as the reservation and business writes.
  Serialization failures roll back that transaction. A serialized null result
  is distinct from absent bytes. Cleanup removes the result with the marker.
- On a duplicate, Once reads the marker after rollback and shares the read with
  [request fingerprinting](0001-request-fingerprinting.md). A fingerprint
  mismatch takes precedence. Missing result bytes yield `Duplicate`.
  Otherwise Once decodes the bytes to the operation's result type and returns
  `Replayed<T>` with the duplicate context. Decode failures propagate to the
  caller without rerunning the action.

## Consequences

The application controls how much data is retained by choosing the returned
type. HTTP response reconstruction stays in the application. Stored bytes
carry no separate class name or format metadata, so applications must keep
their result types and serializers compatible with values written within the
marker retention period.

## Follow-up Work

- Specify how annotated and programmatic calls supply the runtime result type,
  including generic types.
- Decide whether Once enforces a maximum stored result size.
