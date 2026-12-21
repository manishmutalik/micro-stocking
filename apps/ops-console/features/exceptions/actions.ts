/**
 * Exception fixes as server actions. Every one needs a reason, which the backend writes to the audit
 * log (OPS-01); the suggested fix closes the entry by itself, "Resolve" closes it with the reason.
 *
 * Feature: exceptions. App: Ops console. Rules: OPS-01, OPS-03, DLV-04, DSP-03, ORD-07.
 */
"use server";

import type { components } from "@microstock/api-client";
import { revalidatePath } from "next/cache";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

/** Result shown under the form. */
export interface FixState {
  readonly error?: string;
  readonly done?: boolean;
}

type Cause = components["schemas"]["ResolveFailureBody"]["cause"];

async function finish(result: unknown): Promise<FixState> {
  // Error bodies are not in the OpenAPI spec, so the client types them as never.
  const { error, response } = result as { error?: unknown; response: Response };
  signInAgainIfUnauthorised(response);
  if (error || !response.ok) return { error: errorMessage(error) };
  revalidatePath("/exceptions");
  revalidatePath("/dispatch");
  return { done: true };
}

/**
 * Applies the entry's suggested fix or resolves it. Form fields: action, id, referenceId, orderId,
 * reason, and for failed deliveries cause; for reassignment stockistId.
 */
export async function fixException(_: FixState, form: FormData): Promise<FixState> {
  const reason = String(form.get("reason") ?? "").trim();
  if (!reason) return { error: "Please give a reason." };
  const action = String(form.get("action"));
  const orderId = String(form.get("orderId") ?? "");
  const api = await backend();
  switch (action) {
    case "RESOLVE_FAILURE":
      return finish(
        await api.POST("/api/v1/failed-deliveries/{id}/resolve", {
          params: { path: { id: String(form.get("referenceId")) } },
          body: { cause: String(form.get("cause") ?? "UNKNOWN") as Cause, note: reason },
        }),
      );
    case "REFUND_DELIVERY_FEE":
      return finish(
        await api.POST("/api/v1/orders/{orderId}/refund-delivery-fee", {
          params: { path: { orderId } },
          body: { reason },
        }),
      );
    case "REFUND_ORDER":
      return finish(
        await api.POST("/api/v1/orders/{orderId}/cancel", {
          params: { path: { orderId } },
          body: { reason },
        }),
      );
    case "REASSIGN":
      return finish(
        await api.POST("/api/v1/assignments/{orderId}/override", {
          params: { path: { orderId } },
          body: { stockistId: String(form.get("stockistId")), reason },
        }),
      );
    default:
      return finish(
        await api.POST("/api/v1/exceptions/{id}/resolve", {
          params: { path: { id: String(form.get("id")) } },
          body: { reason },
        }),
      );
  }
}
