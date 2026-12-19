"use server";
/**
 * Server actions for checkout: phone OTP sign-in (IDN-01), the customer's saved details, placing
 * the order and the demo payment. The customer token lives in an httpOnly cookie and never reaches
 * browser JavaScript. Feature: checkout. App: Storefront.
 */
import { createApiClient, type components } from "@microstock/api-client";
import { cookies, headers } from "next/headers";
import { backend, backendUrl, errorMessage } from "@/lib/backend";

const TOKEN_COOKIE = "customer_token";

/** The order and payment returned by checkout. */
export type Checkout = components["schemas"]["CheckoutView"];
/** The returning customer's saved phone tail and address. */
export type Saved = components["schemas"]["SavedCustomerView"];

type Result<T> = { readonly ok: T } | { readonly error: string; readonly field?: string };

async function customerClient() {
  const token = (await cookies()).get(TOKEN_COOKIE)?.value;
  return token ? createApiClient({ baseUrl: backendUrl, getToken: () => token }) : undefined;
}

/** Sends a code to the phone. In the demo the code comes back so the field fills itself (design S4). */
export async function requestOtp(phone: string): Promise<Result<{ challengeId: string; devCode?: string }>> {
  const { data, error } = await backend().POST("/api/v1/auth/otp/request", {
    body: { phone, purpose: "CUSTOMER" },
  });
  return data
    ? { ok: { challengeId: data.challengeId, devCode: data.devCode ?? undefined } }
    : { error: errorMessage(error) };
}

/** Checks the code and keeps the customer signed in on this device. */
export async function verifyOtp(challengeId: string, code: string): Promise<Result<true>> {
  const { data, error } = await backend().POST("/api/v1/auth/otp/verify", { body: { challengeId, code } });
  if (!data) return { error: errorMessage(error) };
  const host = (await headers()).get("host") ?? "";
  const localhost = /^(localhost|127\.0\.0\.1)(:\d+)?$/.test(host);
  (await cookies()).set(TOKEN_COOKIE, data.token, {
    httpOnly: true,
    sameSite: "lax",
    secure: !localhost,
    path: "/",
    expires: new Date(data.expiresAt),
  });
  return { ok: true };
}

/** The signed-in customer's saved details for the store, or undefined when not signed in. */
export async function savedDetails(slug: string): Promise<Saved | undefined> {
  const api = await customerClient();
  if (!api) return undefined;
  const { data, response } = await api.GET("/api/v1/storefront/{slug}/me", {
    params: { path: { slug } },
    cache: "no-store",
  });
  if (response.status === 401 || response.status === 403) (await cookies()).delete(TOKEN_COOKIE);
  return data;
}

/** Signs the customer out on this device ("Not you?"). */
export async function signOut(): Promise<void> {
  (await cookies()).delete(TOKEN_COOKIE);
}

/** The address and delivery choice sent to checkout. */
export interface CheckoutInput {
  readonly deliveryOption: "SAME_DAY" | "EXPRESS";
  readonly latitude: number;
  readonly longitude: number;
  readonly flat: string;
  readonly building: string;
  readonly landmark?: string;
  readonly instructions?: string;
}

/** Places the order and starts the payment (ORD-02: prepaid only). */
export async function placeOrder(cartId: string, input: CheckoutInput): Promise<Result<Checkout>> {
  const api = await customerClient();
  if (!api) return { error: "Please verify your phone number first.", field: "phone" };
  const { data, error } = await api.POST("/api/v1/carts/{id}/checkout", {
    params: { path: { id: cartId } },
    body: input,
  });
  if (data) return { ok: data };
  const field = (error as { details?: { field?: unknown } } | undefined)?.details?.field;
  return { error: errorMessage(error), field: typeof field === "string" ? field : undefined };
}

/** Completes the demo gateway's payment as if the customer paid. */
export async function completeDemoPayment(paymentId: string, method: "UPI" | "CARD"): Promise<Result<true>> {
  const { data, error } = await backend().POST("/api/v1/payments/{id}/demo-capture", {
    params: { path: { id: paymentId } },
    body: { method },
  });
  return data ? { ok: true } : { error: errorMessage(error) };
}
