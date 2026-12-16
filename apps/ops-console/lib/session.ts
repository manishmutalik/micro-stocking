/**
 * The signed-in staff session, kept server-side: the backend token lives in an httpOnly cookie and
 * never reaches browser JavaScript. Every backend call from the ops console goes through
 * {@link backend}, which adds the token.
 *
 * Module: apps/ops-console. Rules: IDN-05 (staff sign in only through single sign-on).
 */
import "server-only";
import { createApiClient, type ApiError } from "@microstock/api-client";
import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";

/** Where the backend runs. */
export const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";

const TOKEN_COOKIE = "ops_token";

/** The staff token from the cookie, if signed in. */
export async function staffToken(): Promise<string | undefined> {
  return (await cookies()).get(TOKEN_COOKIE)?.value;
}

/** Stores the token after sign-in; the cookie ends when the token does. */
export async function saveStaffToken(token: string, expiresAt: string): Promise<void> {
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
export async function clearStaffToken(): Promise<void> {
  (await cookies()).delete(TOKEN_COOKIE);
}

/**
 * A typed backend client carrying the staff token. Sends the person to sign-in if there is no token.
 */
export async function backend() {
  const token = await staffToken();
  if (!token) redirect("/sign-in");
  return createApiClient({ baseUrl: backendUrl, getToken: () => token });
}

/** Sends the person to sign-in again when the backend says the token is no longer valid. */
export function signInAgainIfUnauthorised(response: Response): void {
  if (response.status === 401) redirect("/sign-in?expired=1");
}

/** The plain-language message from a backend error body (shared error model). */
export function errorMessage(error: unknown, fallback = "Something went wrong. Please try again."): string {
  const message = (error as Partial<ApiError> | undefined)?.message;
  return typeof message === "string" && message.length > 0 ? message : fallback;
}
