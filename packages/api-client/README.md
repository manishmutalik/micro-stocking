# @microstock/api-client

Typed TypeScript client for the backend, generated from its OpenAPI spec.

## How it is produced

1. The backend publishes its spec at `/v3/api-docs` (springdoc).
2. `FoundationsIT` in `backend/app` writes it to `packages/api-client/openapi.json` on every test run.
3. `pnpm api:generate` turns it into `src/schema.d.ts` with `openapi-typescript`.
4. CI fails if `openapi.json` or `schema.d.ts` is out of date, so the client never drifts from the API.

## Usage

```ts
import { createApiClient } from "@microstock/api-client";

const api = createApiClient({ baseUrl: "http://localhost:8080", getToken: () => token });
const { data, error } = await api.GET("/api/v1/system/status");
```

Errors come back in the shared error format (`ApiError`: code, message, details, requestId).
