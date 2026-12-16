# 0006. One error body for every API

- Status: Accepted
- Date: 2026-12-16
- Rules: BRP-04

## Decision

Every error response has the same JSON body:

```json
{
  "code": "VALIDATION_FAILED",
  "message": "Some fields are missing or invalid.",
  "details": {},
  "requestId": "..."
}
```

- `code` is stable and machine-readable (`ErrorCode`); modules add their own codes.
- `message` is plain language a person can act on (BRP-04).
- `details` holds extra facts, for example field errors.
- `requestId` matches the `X-Request-Id` response header and the logs (MDC `requestId`). Clients may
  send their own `X-Request-Id`; unsafe values are replaced.
- Business refusals throw `DomainException` (or a subclass); `ApiExceptionHandler` maps them.
  Security errors (401/403) use the same body. Unexpected errors return `INTERNAL` without internals.
