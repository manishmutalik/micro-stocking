/**
 * Dispatch board actions as server actions: plan a slot now, book a trip by hand, and drive the test
 * carrier. Planning and booking are audited by the backend (OPS-01).
 *
 * Feature: dispatch. App: Ops console. Rules: DSP-04, DLV-01, DLV-05, OPS-01.
 */
"use server";

import type { components } from "@microstock/api-client";
import { revalidatePath } from "next/cache";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

/** Result shown next to the button. */
export interface BoardState {
  readonly error?: string;
  readonly done?: string;
}

type SimulateStatus = components["schemas"]["SimulateBody"]["status"];

async function finish(result: unknown, done: string): Promise<BoardState> {
  // Error bodies are not in the OpenAPI spec, so the client types them as never.
  const { error, response } = result as { error?: unknown; response: Response };
  signInAgainIfUnauthorised(response);
  if (error || !response.ok) return { error: errorMessage(error) };
  revalidatePath("/dispatch");
  return { done };
}

/** DSP-04: plans the slot's packed orders into trips now. Form field: slotId. */
export async function planSlot(_: BoardState, form: FormData): Promise<BoardState> {
  const api = await backend();
  return finish(
    await api.POST("/api/v1/slots/{slotId}/plan", {
      params: { path: { slotId: String(form.get("slotId")) } },
    }),
    "Trips planned.",
  );
}

/**
 * DLV-05: books a trip: for a carrier booked by hand, after booking it in the carrier's app, with its
 * booking ID and price. Form fields: tripId, carrierCode, externalId, priceRupees, reason.
 */
export async function bookTrip(_: BoardState, form: FormData): Promise<BoardState> {
  const reason = String(form.get("reason") ?? "").trim();
  if (!reason) return { error: "Please give a reason." };
  const rupees = Number.parseFloat(String(form.get("priceRupees") ?? ""));
  const api = await backend();
  return finish(
    await api.POST("/api/v1/trips/{tripId}/book", {
      params: { path: { tripId: String(form.get("tripId")) } },
      body: {
        carrierCode: String(form.get("carrierCode")),
        externalId: String(form.get("externalId") ?? "").trim() || undefined,
        pricePaise: Number.isFinite(rupees) ? Math.round(rupees * 100) : undefined,
        reason,
      },
    }),
    "Booked.",
  );
}

/** Makes the test carrier send a status webhook for a trip. Form fields: tripId, status. */
export async function simulateCarrier(_: BoardState, form: FormData): Promise<BoardState> {
  const status = String(form.get("status")) as SimulateStatus;
  const api = await backend();
  return finish(
    await api.POST("/api/v1/carriers/fake/simulate", {
      body: {
        tripId: String(form.get("tripId")),
        status,
        failureCause: status === "FAILED" ? "CUSTOMER_UNAVAILABLE" : undefined,
      },
    }),
    "Sent.",
  );
}
