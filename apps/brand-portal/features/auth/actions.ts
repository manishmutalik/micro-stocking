/**
 * Phone OTP sign-in for brand users, as server actions. Brand users sign in with their phone like
 * stockists (ADR 0013); the backend limits tries and requests (IDN-01).
 *
 * Feature: auth. App: Brand portal. Rules: IDN-01.
 */
"use server";

import { redirect } from "next/navigation";
import { clearBrandToken, errorMessage, publicBackend, saveBrandToken } from "@/lib/session";

/** State of the two-step sign-in form. */
export interface OtpState {
  readonly phone?: string;
  readonly challengeId?: string;
  /** Only in local development: the backend echoes the code until SMS is set up (step 6). */
  readonly devCode?: string;
  readonly error?: string;
}

/** Step 1: sends a code to the phone. Form field: phone. */
export async function requestCode(_: OtpState, form: FormData): Promise<OtpState> {
  const phone = String(form.get("phone") ?? "").trim();
  if (!phone) return { error: "Enter your mobile number." };
  const { data, error } = await publicBackend()
    .POST("/api/v1/auth/otp/request", { body: { phone, purpose: "BRAND" } })
    .catch(() => ({
      data: undefined,
      error: { message: "The service is not reachable. Please try again." },
    }));
  if (!data) return { error: errorMessage(error) };
  return { phone, challengeId: data.challengeId, devCode: data.devCode ?? undefined };
}

/** Step 2: checks the code, stores the token and continues to onboarding. Fields: challengeId, code. */
export async function verifyCode(previous: OtpState, form: FormData): Promise<OtpState> {
  const challengeId = String(form.get("challengeId") ?? "");
  const code = String(form.get("code") ?? "").trim();
  if (!code) return { ...previous, error: "Enter the code from the SMS." };
  const { data, error } = await publicBackend()
    .POST("/api/v1/auth/otp/verify", { body: { challengeId, code } })
    .catch(() => ({
      data: undefined,
      error: { message: "The service is not reachable. Please try again." },
    }));
  if (!data) return { ...previous, error: errorMessage(error) };
  await saveBrandToken(data.token, data.expiresAt);
  redirect(data.brandId ? "/onboarding" : "/sign-up");
}

/** Signs out. */
export async function signOut(): Promise<void> {
  await clearBrandToken();
  redirect("/");
}
