/**
 * Server-side access to the backend for the Storefront. Customers never sign in to browse, so
 * every call here is to a public endpoint. Module: apps/storefront.
 */
import "server-only";
import { createApiClient, type ApiError, type components } from "@microstock/api-client";

/** Where the backend runs. */
export const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";

/** A typed client for public endpoints. */
export function backend() {
  return createApiClient({ baseUrl: backendUrl });
}

/** `GET /storefront/{slug}`: one verified brand and its products. */
export type StorefrontPage = components["schemas"]["StorefrontPage"];
/** One product on the store page. */
export type StorefrontProduct = components["schemas"]["StorefrontProduct"];

/**
 * The brand's store page, or undefined when there is no such (verified) store. Cached for a minute
 * so a shared Instagram link opens instantly even while the backend wakes up (STF-04).
 */
export async function storefrontPage(slug: string): Promise<StorefrontPage | undefined> {
  const { data, response } = await backend().GET("/api/v1/storefront/{slug}", {
    params: { path: { slug } },
    next: { revalidate: 60 },
  });
  if (response.status === 404) return undefined;
  if (!data) throw new Error(`Store page failed with ${response.status}`);
  return data;
}

/** The plain-language message from a backend error body (shared error model). */
export function errorMessage(error: unknown, fallback = "Something went wrong. Please try again."): string {
  const message = (error as Partial<ApiError> | undefined)?.message;
  return typeof message === "string" && message.length > 0 ? message : fallback;
}
