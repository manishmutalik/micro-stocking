/**
 * Staff sign-in and sign-out as server actions. The ID token from Google Workspace or Microsoft
 * Entra is exchanged at `POST /api/v1/auth/staff/sso`; the backend checks it and the staff list.
 * In local development the backend also accepts the `DEV` provider with a `dev:<staff email>` token.
 *
 * Feature: auth. App: Ops console. Rules: IDN-05.
 */
"use server";

import { createApiClient } from "@microstock/api-client";
import { redirect } from "next/navigation";
import { backendUrl, clearStaffToken, errorMessage, saveStaffToken } from "@/lib/session";

/** What the sign-in form shows after a failed attempt. */
export interface SignInState {
  readonly error?: string;
}

async function exchange(provider: "GOOGLE" | "MICROSOFT" | "DEV", idToken: string): Promise<SignInState> {
  const api = createApiClient({ baseUrl: backendUrl });
  const { data, error } = await api
    .POST("/api/v1/auth/staff/sso", { body: { provider, idToken } })
    .catch(() => ({ data: undefined, error: { message: "The backend is not reachable." } }));
  if (!data) return { error: errorMessage(error, "Sign-in was not accepted.") };
  await saveStaffToken(data.token, data.expiresAt);
  redirect("/approvals");
}

/** Signs in with a Google Workspace ID token (from Google Identity Services in the browser). */
export async function signInWithGoogle(credential: string): Promise<SignInState> {
  return exchange("GOOGLE", credential);
}

/** Local development only: signs in as a seeded staff member by email (backend `DEV` provider). */
export async function signInForDevelopment(_: SignInState, form: FormData): Promise<SignInState> {
  const email = String(form.get("email") ?? "").trim();
  if (!email) return { error: "Enter a staff email." };
  return exchange("DEV", `dev:${email}`);
}

/** Signs out. */
export async function signOut(): Promise<void> {
  await clearStaffToken();
  redirect("/sign-in");
}
