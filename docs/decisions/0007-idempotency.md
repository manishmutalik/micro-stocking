# 0007. Idempotency keys claimed in their own transaction

- Status: Accepted
- Date: 2026-12-16
- Rules: DLV-03, PAY-06, SHP-01

## Decision

- `IdempotencyService.execute(scope, key, fingerprint, ...)` is used by create-order, payment,
  carrier and webhook calls. HTTP clients send the key in the `Idempotency-Key` header; webhooks use
  the provider's event ID as the key.
- The key is claimed (`IN_PROGRESS`) in its own short transaction before the action runs, so two
  concurrent requests can't both run it. On success the result is stored (`COMPLETED`) and returned
  to every retry. On failure the claim is deleted so the client can retry with the same key.
- The same key with a different request fingerprint is refused (`IDEMPOTENCY_KEY_REUSED`, 422); a
  retry while the first call is still running gets `IDEMPOTENT_REQUEST_IN_PROGRESS` (409).
- A claim left behind by a crash expires after `microstock.idempotency.in-progress-lease`.

## Consequences

The action runs in its own transaction(s), separate from the claim. If the process dies after the
action commits but before the result is stored, a retry after the lease runs the action again, so
actions must also be naturally safe to repeat where money or stock is involved (for example by a
unique constraint on the external reference).
