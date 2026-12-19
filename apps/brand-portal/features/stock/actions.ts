/**
 * Stock server actions: the suggested split, sending stock (one inbound note per stockist) and
 * return requests.
 *
 * Feature: stock. App: Brand portal. Rules: INV-02 (the backend refuses short shelf life early),
 * IDN-02 (only verified stockists), BRP-04 (plain-language errors from the backend).
 */
"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { backend, currentUser, errorMessage } from "@/lib/session";
import { returnSchema, sendStockSchema, type SplitRow } from "./schema";

/** State of the send-stock form. */
export interface SendState {
  readonly error?: string;
  readonly split?: readonly SplitRow[];
}

/** Asks the backend how to split the units across stockists. Fields: skuId, units, unitsPerCarton. */
export async function suggestSplit(_: SendState, form: FormData): Promise<SendState> {
  const me = await currentUser();
  const parsed = sendStockSchema
    .pick({ skuId: true, units: true, unitsPerCarton: true })
    .safeParse(Object.fromEntries(form));
  if (!me?.brandId) redirect("/sign-in");
  if (!parsed.success) return { error: parsed.error.issues[0]?.message };
  const api = await backend();
  const { data, error } = await api.GET("/api/v1/brands/{brandId}/inbound-split", {
    params: { path: { brandId: me.brandId }, query: parsed.data },
    cache: "no-store",
  });
  if (!data) return { error: errorMessage(error) };
  return { split: data };
}

/**
 * Creates one inbound note per stockist with units, then shows the labels to print. Fields: the
 * product line plus `units:<stockistId>` per stockist.
 */
export async function sendStock(_: SendState, form: FormData): Promise<SendState> {
  const me = await currentUser();
  if (!me?.brandId) redirect("/sign-in");
  const parsed = sendStockSchema.safeParse(Object.fromEntries(form));
  if (!parsed.success) return { error: parsed.error.issues[0]?.message };
  const perStockist = [...form.entries()]
    .filter(([key]) => key.startsWith("units:"))
    .map(([key, value]) => ({ stockistId: key.slice("units:".length), units: Number(value) }))
    .filter((row) => Number.isInteger(row.units) && row.units > 0);
  if (perStockist.length === 0) return { error: "Give at least one stockist some units." };
  const api = await backend();
  const created: string[] = [];
  for (const { stockistId, units } of perStockist) {
    const { data, error } = await api.POST("/api/v1/inbound-notes", {
      body: {
        brandId: me.brandId,
        stockistId,
        lines: [
          {
            skuId: parsed.data.skuId,
            units,
            unitsPerCarton: parsed.data.unitsPerCarton,
            batchNumber: parsed.data.batchNumber,
            expiryDate: parsed.data.expiryDate,
          },
        ],
      },
    });
    if (!data) {
      const sent =
        created.length > 0 ? ` ${created.length} delivery(ies) were already created; see Deliveries.` : "";
      return { error: errorMessage(error) + sent };
    }
    created.push(data.id);
  }
  revalidatePath("/stock");
  redirect(`/stock/labels?notes=${created.join(",")}`);
}

/** State of the return form. */
export interface ReturnState {
  readonly error?: string;
}

/** Asks for stock back. Fields: skuId, batchId (optional), units, reason. */
export async function requestReturn(_: ReturnState, form: FormData): Promise<ReturnState> {
  const me = await currentUser();
  if (!me?.brandId) redirect("/sign-in");
  const parsed = returnSchema.safeParse(Object.fromEntries(form));
  if (!parsed.success) return { error: parsed.error.issues[0]?.message };
  const api = await backend();
  const { data, error } = await api.POST("/api/v1/brands/{brandId}/return-requests", {
    params: { path: { brandId: me.brandId } },
    body: { ...parsed.data, batchId: parsed.data.batchId || null, stockistId: null },
  });
  if (!data) return { error: errorMessage(error) };
  revalidatePath("/stock");
  redirect("/stock?returned=1");
}

/** Cancels a delivery that hasn't been received. Field: noteId. */
export async function cancelDelivery(form: FormData): Promise<void> {
  const api = await backend();
  await api.POST("/api/v1/inbound-notes/{id}/cancel", {
    params: { path: { id: String(form.get("noteId")) } },
  });
  revalidatePath("/stock");
}
