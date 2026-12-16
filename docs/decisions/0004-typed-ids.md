# 0004. Typed IDs as Kotlin value classes over UUIDv7

- Status: Accepted
- Date: 2026-12-16

## Decision

- Every kind of record has its own ID type (`BrandId`, `OrderId`, `StockistId`, ...) in
  `com.microstock.shared.api.ids`. They are `@JvmInline value class`es over `UUID`, so they cost
  nothing at runtime and can't be mixed up at compile time.
- New IDs are UUID version 7 (time-ordered) from `UuidV7`, which keeps B-tree indexes compact and
  makes IDs roughly sortable by creation time.
- In JSON an ID is a plain UUID string.
- When writing SQL with `JdbcClient`, pass `id.value` (the raw UUID), never the wrapper.

## Consequences

New ID types are added to `TypedIds.kt` by copying an existing one.
