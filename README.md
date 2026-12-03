<h1 align="center">Namastack Once</h1>

<p align="center">Transactional idempotency with duplicate protection, flexible retention and observability.</p>

---

<div align="center">
  <p>
    <a href="namastack-once-examples/README.md">Examples</a> ·
    <a href="https://github.com/namastack/namastack-once/releases">Releases</a> ·
    <a href="https://github.com/namastack/namastack-once/discussions">Community</a>
  </p>

<a href="https://github.com/namastack/namastack-once/releases/latest"><img src="https://img.shields.io/github/v/release/namastack/namastack-once?style=flat-square" alt="Release"></a>
<a href="https://github.com/namastack/namastack-once/actions/workflows/gradle-test.yml"><img src="https://img.shields.io/github/actions/workflow/status/namastack/namastack-once/gradle-test.yml?branch=main&amp;style=flat-square&amp;label=build" alt="Build"></a>
<a href="https://codecov.io/github/namastack/namastack-once"><img src="https://img.shields.io/codecov/c/github/namastack/namastack-once?style=flat-square" alt="Coverage"></a>
<a href="https://github.com/namastack/namastack-once/stargazers"><img src="https://img.shields.io/github/stars/namastack/namastack-once?style=flat-square" alt="GitHub Stars"></a>
<a href="LICENSE"><img src="https://img.shields.io/github/license/namastack/namastack-once?style=flat-square" alt="License"></a>
</div>

---

Namastack Once is an open-source **transactional idempotency implementation for Spring Boot**, built for reliable
business operations with Java and Kotlin.

It commits a duplicate-detection marker atomically with your business data and skips repeated operations sharing the
same scope and key, with built-in support for retention, cleanup and observability — using your existing database.

**[Explore the examples →](namastack-once-examples/README.md)**

## Why Namastack Once?

Reliable duplicate protection becomes surprisingly difficult once retries, concurrency and multiple application
instances enter the picture.

Namastack Once handles these concerns as part of your Spring Boot application.

* **Transactional guarantees** — commit the marker and protected business writes in one local transaction
* **Duplicate protection** — skip already committed work identified by a stable scope and key
* **Concurrent consumers** — coordinate duplicate detection across instances through the shared database
* **Annotation and programmatic APIs** — use `@Idempotent` or `IdempotencyOperations.execute`
* **Flexible retention** — retain markers indefinitely or configure expiry with automatic cleanup
* **Observability** — optional Micrometer metrics and distributed tracing for execution and cleanup
* **Flexible persistence** — JDBC for relational databases and native MongoDB transactions
* **Multiple instances** — configure named Once beans for separate databases or marker tables
* **Spring Modulith support** — protect asynchronous module listeners against repeated delivery

---

## How It Works

Once reserves a marker for the operation's scope and key, runs your business operation and commits both together.
A duplicate skips the operation; a failure rolls back the transaction so a later delivery can try again.

<div align="center">
  <picture>
    <source
      media="(prefers-color-scheme: dark)"
      srcset="./.github/assets/idempotency_diagram_dark.svg"
    >
    <source
      media="(prefers-color-scheme: light)"
      srcset="./.github/assets/idempotency_diagram_light.svg"
    >
    <img
      src="./.github/assets/idempotency_diagram_light.svg"
      alt="Namastack Once flow: reserve a marker for the scope and key; skip duplicates, commit successful business operations with their marker, or roll back failures."
      width="600"
    >
  </picture>
</div>

Protected writes must share Once's database resource and transaction manager. Remote calls and other external effects
are outside that transaction. Once owns the transaction, so invoke it outside an existing transaction.

---

## Request fingerprinting

Run the [payment fingerprinting example](namastack-once-examples/namastack-once-example-fingerprinting)
to see both APIs handle a retry with a new trace ID and a retry with a changed amount.

Register an `IdempotencyFingerprintProvider<T>` as a Spring bean and mark one
parameter with `@IdempotencyFingerprint`. Spring selects the provider by the
parameter type and honors `@Primary`. Use `providerBean` to select a specific bean by name.
A payment provider, for example, can fingerprint the amount and currency of
a command and ignore its trace ID. Providers return stable strings suitable
for storage and can override `version()` when their computation changes.

Programmatic callers supply one value and its provider version. Kotlin callers can omit version `1`.

```kotlin
val request = IdempotencyRequest.of("order.create", command.requestId)
    .withFingerprint(provider.fingerprint(command), provider.version())
val result = once.execute(request) { orderService.create(command) }
```

A retry with comparable but different content returns `IdempotencyResult.Mismatch`.
The original marker still protects the key. Equal fingerprints, older markers
without fingerprints, and incompatible versions produce `Duplicate`. Annotated
`void` and `Unit` methods skip the body in both cases. Result-returning callers
can handle each outcome with `fold(onExecuted, onDuplicate, onMismatch)`.

Before deploying Once 0.2.0 with an **existing JDBC marker table**, add the nullable
`request_fingerprint` column using the type in the bundled schema for your
database. Every marker insert uses this column. Once checks that the encoded fingerprint, including its version, fits
in 512 ASCII characters before reservation. Schema initialization creates new tables only. Existing MongoDB
markers need no migration.

## Documentation

User documentation is maintained in a separate repository. This repository contains runnable examples
and guidance for contributors.

* **[Examples →](namastack-once-examples/README.md)** — Java, Kotlin, PostgreSQL, MongoDB, Modulith and tracing
* **[Build and Test →](CONTRIBUTING.md#building-the-project)** — local development and database verification

---

## Releases and Compatibility

Published versions and release notes are available on the
**[Releases page](https://github.com/namastack/namastack-once/releases)**. Development builds use the `-SNAPSHOT` version suffix.

The project targets Java 17 or later and Spring Boot 4.2. Review the
**[Release Guide](RELEASING.md)** for versioning and release procedures, and the
**[Security Policy](SECURITY.md)** for supported versions and vulnerability reporting.

---

## Community

Namastack Once is open source and contributions of all sizes are welcome.

* [GitHub Discussions](https://github.com/namastack/namastack-once/discussions) — questions, ideas and general
  discussion
* [GitHub Issues](https://github.com/namastack/namastack-once/issues) — bugs and feature requests
* [Discord](https://discord.gg/XNHP5Yhxy7) — chat with the community
* [Contributing Guide](CONTRIBUTING.md) — contribute to the project
* [Project Governance](GOVERNANCE.md) — roles and decision-making process

---

## Contributors

Thanks to everyone who has contributed to Namastack Once.

[![Contributors](https://contrib.rocks/image?repo=namastack/namastack-once)](https://github.com/namastack/namastack-once/graphs/contributors)

---

## Support the Project

Namastack Once is independently developed and maintained as open-source software.

If Namastack Once helps you or your team, sponsoring the project helps support its continued development, maintenance
and documentation.

[![Sponsor Namastack](https://img.shields.io/badge/Sponsor-Namastack-ea4aaa?style=for-the-badge&logo=github)](https://github.com/sponsors/namastack)

---

## License

Namastack Once is licensed under the [Apache License 2.0](LICENSE).
