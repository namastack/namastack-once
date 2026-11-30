# ADR-0002: Result Storage

- **Status:** Proposed
- **Date:** 2026-11-30
- **Decision owner:** @Alek96
- **Discussion:** TBD
- **Supersedes:** —

## Context

Once reserves a marker for scope and idempotency key in the same local transaction as the
business writes. When the marker already exists, the action is skipped and the invocation
returns `Duplicate`, which carries only identity metadata (`IdempotencyDuplicateContext`).
The value computed by the first invocation is not available.

Many callers need that value to answer a retry the same way as the original request:

- an HTTP API returns `201 Created` with the new order's ID for the first request, and
  should return the same body for a retry instead of an empty `200 OK`,
- a request/reply message handler sends a reply, and a redelivered request should get
  the same reply,
- a client that lost the response retries to learn the ID of the created resource.

Today an application can only look the value up itself, for example by querying the
order by its request ID. This works when the business data contains the key, but needs
a dedicated query per operation and fails when the value is not derivable from stored
business data.

Once commits the marker together with the business writes. A concurrent invocation with
the same identity waits on the marker's uniqueness constraint until the first
transaction completes (SQL databases), so the duplicate is decided only after the first
invocation committed. A value written in the same transaction as the marker is therefore
available to every duplicate, and Once does not need an "in progress" state.

Storing results affects several parts of the project at once:

- **Public API:** `Duplicate`, `@Idempotent` and `IdempotencyRequest` gain new concepts.
- **Persistence model:** the marker gains a column in every supported SQL dialect and a
  field in MongoDB, and the repository SPI gains a write and a read.
- **Compatibility:** stored values outlive deployments. A value written by one version of
  the application is read by later versions as long as the marker exists.

This ADR records whether and how Once stores the result of an invocation and how a
duplicate receives it.

## Requirements and Constraints

### Behavior

- Result storage is opt-in per declaration. Declarations without it behave as before and
  don't pay for any extra database work.
- The stored value is written in the transaction that runs the action, so it commits or
  rolls back together with the marker and the business writes.
- A duplicate of an invocation that stored its result can read it, both from annotated
  methods and from the programmatic `IdempotencyOperations` API, in Java and Kotlin.
- The reader decides how to interpret the stored value. A value written by an older
  version of the application can still be read, for example into a different class or by
  extracting single properties.
- A duplicate whose marker holds no stored value is reported as a normal `Duplicate`.

### Constraints

- The project is at version 0.1.0. Public API and persistence schema can still change
  without a migration path.
- Markers are reserved before the action runs. The reservation is the locking mechanism
  and stays the first statement of the transaction.
- The schema change must be applied to all supported SQL dialects (H2, PostgreSQL,
  MySQL, MariaDB, SQL Server, Oracle) and to MongoDB.
- The API module does not depend on a serialization library.
- Reading the stored value of an existing marker shares its mechanism with reading the
  stored fingerprint ([ADR-0001](0001-request-fingerprinting.md), group I).

### Non-goals

- Storing failures. A failed action rolls back, so there is nothing to store.
- Storing a result for methods without a return value.
- Replaying HTTP responses (status, headers) automatically. A web integration can build
  on this decision later.
- Encrypting stored values. Applications that need it encrypt inside their serializer.

## Considered Options

The options are grouped by the question they answer. Examples use Kotlin and the
following types:

```kotlin
data class CreateOrder(val requestId: UUID, val customerId: String, val total: BigDecimal)
data class OrderCreated(val orderId: String, val status: String)
```

### A. Making the Result Available

#### Option A1: Application lookup

Once stores nothing. On a duplicate, the application loads the result from its own data,
usually by the idempotency key.

- No new concepts, and the duplicate sees the current state instead of a snapshot.
- Needs a query per operation, and the key must be stored with the business data. Values
  that are not derivable from stored data, such as a computed reply, cannot be returned.

```kotlin
is Duplicate -> ok(orders.findByRequestId(cmd.requestId))
```

#### Option A2: Once stores the result

Once stores a representation of the action's result with the marker and gives it to
duplicates.

- One declaration covers every operation, and any returned value can be replayed.
- Business data, possibly personal data, is persisted in the marker table for the
  marker's retention period.

### B. What Is Stored

**Depends on:** A2.

#### Option B1: The returned value

The value returned by the action (the `Executed` value) is stored. To store less, the
method returns less, for example only the order ID.

- No additional concept: what the caller receives on execution is what a duplicate can
  read.
- A method that returns a large object stores all of it.

```kotlin
@Idempotent(scope = "order.create", key = "#cmd.requestId", storeResult = true)
fun create(cmd: CreateOrder): IdempotencyResult<OrderCreated>
```

#### Option B2: A projection selected by a mapper

A mapper `T → S` selects what is stored, for example only `orderId`.

- The method can return a full object while storing a small part.
- A new concept, and a duplicate receives `S` while `Executed` carries `T`, which the
  result type has to express.

```kotlin
class OrderIdResult : IdempotencyResultMapper<OrderCreated, String> {
    override fun map(value: OrderCreated) = value.orderId
}
```

### C. Turning the Result into a Stored Value

**Depends on:** A2.

#### Option C1: Serializer SPI with a JSON default

`IdempotencyOperations` uses an `IdempotencyResultSerializer`. Once provides a Jackson
implementation based on the application's `JsonMapper`, so the application's
configuration applies.

- Works for any value without per-declaration code, and the reader can deserialize into
  any class the JSON fits.
- Applications without Jackson must provide their own serializer.

```kotlin
interface IdempotencyResultSerializer {
    fun serialize(value: Any?): String
    fun <R> deserialize(value: String, type: Class<R>): R
}
```

#### Option C2: Application codec per declaration

Each declaration names a codec that encodes and decodes its value.

- Full control per scope, including encryption and compact formats.
- A class per declaration, even when JSON is enough.

#### Option C3: Java serialization

Values are stored with `ObjectOutputStream`.

- No configuration.
- Breaks on class changes, ties stored data to class names, and deserializing database
  content with it is a known security risk. Not viable.

### D. Metadata Stored Next to the Value

**Depends on:** A2.

#### Option D1: Value only

A single column holds the serialized value. The reader chooses how to read it.

- Simplest schema, nothing to keep consistent.
- The reader cannot tell which version of the application wrote the value; it tries
  the classes it knows or reads single properties.

```sql
result_value TEXT NULL   -- {"orderId":"o-17","status":"NEW"}
```

#### Option D2: Value and type name

A second column holds the Java class name of the stored value, and Once deserializes into
that class.

- Duplicates can be read without the caller naming a type.
- Renaming or moving the class makes stored values unreadable, and old and new instances
  disagree during a rolling deployment. Letting database content choose the class to
  instantiate is the vulnerability behind polymorphic deserialization attacks. A class
  name does not change when the class's fields change, so it does not identify the
  format either.

```sql
result_value TEXT         NULL,   -- {"orderId":"o-17","status":"NEW"}
result_type  VARCHAR(255) NULL    -- com.example.OrderCreated
```

#### Option D3: Value and application-defined format

A second column holds a format name and version chosen by the application, such as
`order-created/2`, and the reader decodes per format.

- The reader knows exactly how the value was written, and old formats can be counted
  before their decoder is removed.
- Requires a codec per declaration (C2) and a versioning discipline in the application.

```sql
result_value  TEXT         NULL,   -- {"orderId":"o-17","status":"NEW"}
result_format VARCHAR(100) NULL    -- order-created/2
```

### E. Where the Value Is Stored

**Depends on:** A2.

#### Option E1: Column on the marker table

A nullable text column on the marker table, written with an `UPDATE` of the reserved
marker after the action returns.

- One row per identity, cleanup removes the value with the marker, and the duplicate
  reads it with the same query as the fingerprint.
- The large-text type differs per dialect, and rows of scopes that store results grow.

#### Option E2: Separate result table

A table `once_result` keyed by `idempotency_hash`, written with an `INSERT` after the
action returns.

- The marker table keeps a fixed row size.
- A second table in every dialect and in MongoDB, and cleanup must remove both rows in
  the same batch. A duplicate needs a join or a second read.

#### Option E3: External store

An SPI lets applications store results elsewhere, for example in a cache or object store.

- Large values stay out of the database.
- The value is no longer written atomically with the marker, which removes the main
  guarantee of this design.

### F. Delivering the Value to a Duplicate

**Depends on:** A2.

#### Option F1: Raw value on `Duplicate`

`Duplicate` carries the stored string. The application deserializes it.

- Smallest API, and Once never deserializes.
- Every caller repeats the deserialization, with a mapper it has to obtain.

```kotlin
is Duplicate -> r.storedResult?.let { created(jsonMapper.readValue(it, OrderCreated::class.java)) } ?: ok()
```

#### Option F2: Raw value and typed read on `Duplicate`

`Duplicate` carries a stored result holding the raw string and a `read(Class<R>)` method
that deserializes with the serializer that wrote it. Deserialization happens only when the
caller asks for it.

- One call for the common case, and the raw string for everything else: fallback classes,
  reading single properties, or passing the JSON through.
- The typed read covers only non-generic types.

```kotlin
is Duplicate -> r.storedResult?.read(OrderCreated::class.java)?.let(::created) ?: ok()
```

#### Option F3: New result variant

`IdempotencyResult` gains `Replayed<T>(value, context)` for duplicates with a stored
result.

- Explicit and exhaustive, and the value is typed as `T`.
- One more `fold` branch on top of `Mismatch` from ADR-0001. Once must deserialize before
  returning, so a deserialization failure happens inside Once and requires a type that
  matches `T` at runtime, which generics erase.

#### Option F4: Transparent replay

An annotated method returns the stored value as if it executed.

- No caller changes.
- Hides that the action did not run, and conflicts with the rule that annotated methods
  return `IdempotencyResult` or `void`.

## Decision

TBD

## Rationale

TBD

## Consequences

TBD

## Follow-up Work

TBD

## Solution Implementation Details

This section describes how the selected solution looks. It supports the decision process
only and is removed before the ADR is accepted.

### Mapper

A mapper selects what is stored from the value returned by the action. The default mapper
stores the whole value.

```kotlin
fun interface IdempotencyResultMapper<in T, out S> {
    fun map(value: T): S
}

object WholeIdempotencyResultMapper : IdempotencyResultMapper<Any?, Any?> {
    override fun map(value: Any?): Any? = value
}
```

```kotlin
class OrderIdResult : IdempotencyResultMapper<OrderCreated, String> {
    override fun map(value: OrderCreated) = value.orderId
}
```

- The mapper runs in the transaction owned by Once, after the action returns and before
  serialization. A mapper failure is an action failure: the transaction rolls back, and
  the exception propagates.
- The caller receives the full value in `Executed`. A duplicate reads the mapped value
  `S`, so the reader names `S`, not `T`.
- A mapper may return `null`, which is stored as its serialized form.
- Mappers are plain classes or Spring beans, the same as retention policies.

### Declaration

Result storage is enabled per declaration with `storeResult`. The mapper is selected with
`resultMapper` or `resultMapperBean`, following `retentionPolicy`/`retentionPolicyBean`;
without either, the whole value is stored.

```kotlin
@Idempotent(scope = "order.create", key = "#cmd.requestId", storeResult = true)
fun create(cmd: CreateOrder): IdempotencyResult<OrderCreated>          // stores OrderCreated

@Idempotent(scope = "order.create", key = "#cmd.requestId", storeResult = true,
            resultMapper = OrderIdResult::class)
fun create(cmd: CreateOrder): IdempotencyResult<OrderCreated>          // stores the order ID
```

```kotlin
IdempotencyRequest.of("order.create", cmd.requestId).withStoredResult()                 // whole value
IdempotencyRequest.of("order.create", cmd.requestId).withStoredResult(OrderIdResult())  // projection
```

- `resultMapper` defaults to `WholeIdempotencyResultMapper::class`. A non-default class is
  resolved to a bean of that class if one exists, otherwise instantiated by Spring.
  `resultMapperBean` selects a bean by name and is mutually exclusive with a non-default
  class.
- Setting `resultMapper` or `resultMapperBean` without `storeResult = true` fails at
  startup.
- On annotated methods, startup validates that the mapper's input type `T` accepts the
  method's `IdempotencyResult<T>` type argument.
- `IdempotencyRequest` is not typed by the action's result, so a programmatic mapper whose
  input type does not match the action's value fails at runtime with a
  `ClassCastException`, rolling the transaction back.
- `storeResult = true` on a method returning `void`/`Unit` fails at startup.
  `executeWithoutResult` with a request that stores its result is rejected with an
  `IllegalArgumentException`.

### Serializer

```kotlin
interface IdempotencyResultSerializer {
    fun serialize(value: Any?): String
    fun <R> deserialize(value: String, type: Class<R>): R
}
```

- The interface lives in the API module, so it has no serialization dependency.
- Each `IdempotencyOperations` instance has one serializer. Auto-configuration provides a
  Jackson implementation backed by the application's `JsonMapper` bean when Jackson is on
  the classpath. Without a serializer, a declaration with `storeResult = true` fails at
  startup, and a programmatic request that stores its result is rejected.
- The application's `JsonMapper` configuration decides how tolerant reads are, for
  example whether unknown properties fail.
- A `null` result is stored as its serialized form (`null` in JSON), so "the action
  returned null" and "nothing was stored" stay distinguishable.

### Storage

A nullable column `result_value` on the marker table and a field `result` in MongoDB. No
type or format metadata is stored.

| Database | Type |
|---|---|
| H2 | `CLOB` |
| PostgreSQL | `TEXT` |
| MySQL, MariaDB | `LONGTEXT` |
| SQL Server | `NVARCHAR(MAX)` |
| Oracle | `CLOB` |
| MongoDB | string |

After the action returns, and only for declarations that store their result, Once
maps and serializes the value and updates the reserved marker in the same transaction. The
repository SPI gains:

```kotlin
interface IdempotencyMarkerRepository {
    fun reserve(marker: IdempotencyMarker): Boolean
    fun storeResult(keyHash: String, value: String)      // new, in the transaction owned by Once
}
```

```sql
UPDATE once_marker SET result_value = :value WHERE idempotency_hash = :keyHash
```

- A serialization failure is an action failure: the transaction rolls back, and the
  exception propagates.
- The stored value is removed together with the marker by cleanup. It has the marker's
  retention.

### Reading on a Duplicate

The stored value is read with the same mechanism as the stored fingerprint (ADR-0001,
group I), so both features need at most one read per duplicate. Declarations that store
neither a fingerprint nor a result keep the single insert.

```kotlin
data class Duplicate<T>(
    val context: IdempotencyDuplicateContext,
    val storedResult: IdempotencyStoredResult?,      // null: nothing stored
)

class IdempotencyStoredResult internal constructor(
    val value: String,
    private val serializer: IdempotencyResultSerializer,
) {
    fun <R> read(type: Class<R>): R = serializer.deserialize(value, type)
    override fun toString() = "IdempotencyStoredResult(***)"
}
```

- `storedResult` is `null` when the marker holds no value: the declaration that created
  the marker did not store its result, or the marker was created before the declaration
  started storing it.
- `read` returns the mapped value, so its type is the mapper's output type `S`.
- `read` deserializes on demand, outside the transaction owned by Once. Failures
  propagate to the caller and do not affect the duplicate decision.
- The raw `value` is available for other reads: a fallback class, a JSON tree to extract
  single properties, or passing the stored JSON through.
- The stored value is not included in `toString()`, because it may contain personal data.

```kotlin
when (val r = orders.create(cmd)) {
    is Executed -> created(r.value)
    is Duplicate -> r.storedResult?.let(::readOrder)?.let(::created) ?: ok()
}

fun readOrder(stored: IdempotencyStoredResult): OrderCreated =
    runCatching { stored.read(OrderCreated::class.java) }
        .getOrElse { OrderCreated(jsonMapper.readTree(stored.value)["orderId"].asString(), "UNKNOWN") }
```

### Interaction with Fingerprints

A `Mismatch` (ADR-0001) never carries a stored result: the stored value belongs to
different request content.

### Open Points

- Whether Once limits the size of a stored value, or leaves it to the application and the
  database.
- Whether `read` gets an overload for generic types (`ParameterizedTypeReference`), or
  generic results are read from `value` by the application.
- Whether Kotlin gets a reified extension `storedResult.read<OrderCreated>()`.
