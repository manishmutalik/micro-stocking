# 0002. Transactional outbox with an in-process relay

- Status: Accepted
- Date: 2026-12-16

## Context

Modules publish events (`OrderPaid`, `StockReserved`, ...). Publishing after commit can lose events on
a crash; publishing before commit can announce changes that roll back.

## Decision

- `EventOutbox.append()` writes the event to `outbox_events` **in the caller's transaction**
  (`Propagation.MANDATORY`: calling it outside a transaction is an error).
- `OutboxRelay` polls unpublished rows every `microstock.outbox.relay-interval`, locking them with
  `FOR UPDATE SKIP LOCKED` so several app instances can run it safely, and hands each event to an
  `EventPublisher`.
- `InProcessEventPublisher` calls every interested `EventHandler` in its own transaction and records
  `(consumer, event_id)` in `processed_events` first, so redelivery never runs a handler twice.
- A failing handler leaves the event unpublished with its attempt count and last error; it is retried
  on the next run. Handlers that already succeeded are skipped.

## Consequences

- Delivery is at least once to the relay, effectively once per handler.
- Moving to Kafka later means a new `EventPublisher`; modules don't change.
- Events are delivered in `occurred_at` order per relay batch; handlers must not assume strict global
  ordering across retries.
