/**
 * Typed API client for the Micro-Stocking Network backend.
 *
 * `schema.d.ts` is generated from `openapi.json`, which the backend test suite exports
 * (`./gradlew :app:test`). Regenerate with `pnpm api:generate` after any API change
 * (definition of done: "OpenAPI spec updated and the TypeScript client regenerated").
 *
 * Module: packages/api-client.
 */
import createClient from "openapi-fetch";
import type { paths } from "./schema";

export type { components, paths } from "./schema";

/** The backend's error body (shared error model: code, message, details, request ID). */
export interface ApiError {
  readonly code: string;
  readonly message: string;
  readonly details: Record<string, unknown>;
  readonly requestId: string;
}

/** Options for {@link createApiClient}. */
export interface ApiClientOptions {
  /** Backend base URL, e.g. `http://localhost:8080`. */
  readonly baseUrl: string;
  /** Returns the current bearer token, if signed in. */
  readonly getToken?: () => string | undefined;
}

/**
 * Creates a typed client. Every call is checked against the backend's OpenAPI spec at compile time.
 *
 * @example
 * const api = createApiClient({ baseUrl: process.env.BACKEND_URL! });
 * const { data } = await api.GET("/api/v1/system/status");
 */
export function createApiClient({ baseUrl, getToken }: ApiClientOptions) {
  const client = createClient<paths>({ baseUrl });
  client.use({
    onRequest({ request }) {
      const token = getToken?.();
      if (token) request.headers.set("Authorization", `Bearer ${token}`);
      return request;
    },
  });
  return client;
}

/** The client type returned by {@link createApiClient}. */
export type ApiClient = ReturnType<typeof createApiClient>;
