/**
 * Shopify server actions: connection code, matching store variants to products, reading products
 * again, checkout delivery options and pushing stock now.
 *
 * Feature: shopify. App: Brand portal. Rules: BRP-01 (own brand only), BRP-04 (plain-language
 * errors from the backend), SHP-02 (only matched variants import and get stock).
 */
"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { backend, currentUser, errorMessage } from "@/lib/session";

/** State of the small forms on the page. */
export interface ShopifyFormState {
  readonly error?: string;
  readonly done?: string;
  readonly code?: string;
  readonly expiresAt?: string;
}

async function brandPath() {
  const me = await currentUser();
  if (!me?.brandId) redirect("/sign-in");
  return { api: await backend(), path: { params: { path: { brandId: me.brandId } } } };
}

/** Makes a connection code to paste in the app inside Shopify. */
export async function makeLinkCode(_: ShopifyFormState): Promise<ShopifyFormState> {
  const { api, path } = await brandPath();
  const { data, error } = await api.POST("/api/v1/brands/{brandId}/shopify/link-code", path);
  if (!data) return { error: errorMessage(error) };
  return { code: data.code, expiresAt: data.expiresAt };
}

/** Matches one store variant to a product, or unmatches it. Fields: variantGid, skuId ("" = none). */
export async function mapVariant(form: FormData): Promise<void> {
  const { api, path } = await brandPath();
  const skuId = String(form.get("skuId") ?? "");
  await api.PUT("/api/v1/brands/{brandId}/shopify/variants/mapping", {
    ...path,
    body: { variantGid: String(form.get("variantGid")), skuId: skuId === "" ? null : skuId },
  });
  revalidatePath("/shopify");
}

/** Reads the store's products again (new products, changed barcodes). */
export async function syncProducts(_: ShopifyFormState): Promise<ShopifyFormState> {
  const { api, path } = await brandPath();
  const { data, error } = await api.POST("/api/v1/brands/{brandId}/shopify/products/sync", path);
  if (!data) return { error: errorMessage(error) };
  revalidatePath("/shopify");
  return { done: "Products read again from Shopify." };
}

/** Rupees typed in a form, as paise; blank means "use the network's fee". */
function paise(value: FormDataEntryValue | null): number | null | "bad" {
  const text = String(value ?? "").trim();
  if (text === "") return null;
  const rupees = Number(text);
  if (!Number.isFinite(rupees) || rupees < 0) return "bad";
  return Math.round(rupees * 100);
}

/** Saves which delivery options the store's checkout offers, and at what price. */
export async function saveDeliveryOptions(_: ShopifyFormState, form: FormData): Promise<ShopifyFormState> {
  const sameDay = paise(form.get("sameDayRate"));
  const express = paise(form.get("expressRate"));
  if (sameDay === "bad" || express === "bad") return { error: "Prices must be amounts in rupees, like 49." };
  const { api, path } = await brandPath();
  const { data, error } = await api.PUT("/api/v1/brands/{brandId}/shopify/delivery-options", {
    ...path,
    body: {
      offerSameDay: form.get("offerSameDay") === "on",
      offerExpress: form.get("offerExpress") === "on",
      sameDayRatePaise: sameDay,
      expressRatePaise: express,
    },
  });
  if (!data) return { error: errorMessage(error) };
  revalidatePath("/shopify");
  return { done: "Saved. Shopify checkout shows the new options within a minute." };
}

/** Sends stock to Shopify now instead of waiting for the next change. */
export async function pushStock(_: ShopifyFormState): Promise<ShopifyFormState> {
  const { api, path } = await brandPath();
  const { response, error } = await api.POST("/api/v1/brands/{brandId}/shopify/stock/push", path);
  if (!response.ok) return { error: errorMessage(error) };
  revalidatePath("/shopify");
  return { done: "Stock update queued. Shopify shows it in a minute or two." };
}
