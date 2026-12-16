/**
 * The signed-in brand user's session, kept server-side: the backend token lives in an httpOnly
 * cookie and never reaches browser JavaScript. Every backend call goes through {@link backend}.
 *
 * Module: apps/brand-portal. Rules: IDN-03 / BRP-01 (the token scopes every call to one brand).
 */
import "server-only";
import { createApiClient, type ApiError } from "@microstock/api-client";
import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";

/** Where the backend runs. */
export const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";

const TOKEN_COOKIE = "brand_token";

/** The token from the cookie, if signed in. */
export async function brandToken(): Promise<string | undefined> {
  return (await cookies()).get(TOKEN_COOKIE)?.value;
}

/** Stores the token; the cookie ends when the token does. */
export async function saveBrandToken(token: string, expiresAt: string): Promise<void> {
  // Secure everywhere except plain-http localhost, where browsers would drop a secure cookie.
  const host = (await headers()).get("host") ?? "";
  const localhost = /^(localhost|127\.0\.0\.1)(:\d+)?$/.test(host);
  (await cookies()).set(TOKEN_COOKIE, token, {
    httpOnly: true,
    sameSite: "lax",
    secure: !localhost,
    path: "/",
    expires: new Date(expiresAt),
  });
}

/** Signs out by dropping the cookie. */
export async function clearBrandToken(): Promise<void> {
  (await cookies()).delete(TOKEN_COOKIE);
}

/** A backend client without a token, for public endpoints and sign-in. */
export function publicBackend() {
  return createApiClient({ baseUrl: backendUrl });
}

/** A typed backend client carrying the brand user's token; sends them to sign-in without one. */
export async function backend() {
  const token = await brandToken();
  if (!token) redirect("/sign-in");
  return createApiClient({ baseUrl: backendUrl, getToken: () => token });
}

/** Who is signed in (`GET /api/v1/me`), or undefined when signed out or the token has expired. */
export async function currentUser() {
  const token = await brandToken();
  if (!token) return undefined;
  const api = createApiClient({ baseUrl: backendUrl, getToken: () => token });
  const { data } = await api.GET("/api/v1/me", { cache: "no-store" }).catch(() => ({ data: undefined }));
  return data;
}

/** The plain-language message from a backend error body (shared error model, BRP-04). */
export function errorMessage(error: unknown, fallback = "Something went wrong. Please try again."): string {
  const message = (error as Partial<ApiError> | undefined)?.message;
  return typeof message === "string" && message.length > 0 ? message : fallback;
}

/** The form field a backend validation error points at, if any (`details.field`). */
export function errorField(error: unknown): string | undefined {
  const field = (error as Partial<ApiError> | undefined)?.details?.field;
  return typeof field === "string" ? field : undefined;
}
