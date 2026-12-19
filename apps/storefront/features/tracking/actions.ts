"use server";
/**
 * Tracking page self-service (ORD-07): reschedule, instructions and reporting an issue with a
 * photo. Addressed by the order's secret tracking token; no sign-in (STF-05).
 * Feature: tracking. App: Storefront.
 */
import type { components } from "@microstock/api-client";
import { backend, backendUrl, errorMessage } from "@/lib/backend";

/** The tracking page data. */
export type Tracking = components["schemas"]["TrackingView"];
type Result = { readonly ok: Tracking } | { readonly error: string };

/** Reads the tracking page (used while waiting for the payment to be confirmed). */
export async function loadTracking(token: string): Promise<Tracking | undefined> {
  const { data } = await backend().GET("/api/v1/tracking/{token}", {
    params: { path: { token } },
    cache: "no-store",
  });
  return data;
}

/** Moves the delivery to another day. */
export async function reschedule(token: string, date: string): Promise<Result> {
  const { data, error } = await backend().POST("/api/v1/tracking/{token}/reschedule", {
    params: { path: { token } },
    body: { date },
  });
  return data ? { ok: data } : { error: errorMessage(error) };
}

/** Saves instructions for the rider. */
export async function saveInstructions(token: string, instructions: string): Promise<Result> {
  const { data, error } = await backend().POST("/api/v1/tracking/{token}/instructions", {
    params: { path: { token } },
    body: { instructions },
  });
  return data ? { ok: data } : { error: errorMessage(error) };
}

/** Reports an issue; `form` carries `kind`, an optional `note` and an optional `photo` file. */
export async function reportIssue(token: string, form: FormData): Promise<Result> {
  const kind = String(form.get("kind") ?? "");
  const note = String(form.get("note") ?? "");
  const body = new FormData();
  const photo = form.get("photo");
  if (photo instanceof File && photo.size > 0) body.append("photo", photo);
  const query = new URLSearchParams({ kind, ...(note ? { note } : {}) });
  const response = await fetch(`${backendUrl}/api/v1/tracking/${encodeURIComponent(token)}/issues?${query}`, {
    method: "POST",
    body,
  });
  const json: unknown = await response.json().catch(() => undefined);
  return response.ok ? { ok: json as Tracking } : { error: errorMessage(json) };
}
