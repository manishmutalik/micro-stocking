"use server";
/**
 * Server actions for the cart: the browser never talks to the backend directly, and every amount it
 * shows comes back from these calls (STF-03). Feature: cart. App: Storefront.
 */
import type { components } from "@microstock/api-client";
import { backend, errorMessage } from "@/lib/backend";

/** A cart priced by the backend. */
export type Cart = components["schemas"]["CartView"];
/** A full quote: delivery options, fees, total, serviceability. */
export type Quote = components["schemas"]["QuoteView"];
/** One line the customer wants. */
export interface LineInput {
  readonly skuId: string;
  readonly quantity: number;
}

/** Result of a cart action: the cart, or a message to show. */
export type CartResult = { readonly cart: Cart } | { readonly error: string; readonly gone?: boolean };

/** Creates a cart for the store, or replaces the lines of an existing one (ORD-01). */
export async function saveCart(
  slug: string,
  cartId: string | undefined,
  lines: LineInput[],
): Promise<CartResult> {
  const api = backend();
  const result = cartId
    ? await api.PATCH("/api/v1/carts/{id}", { params: { path: { id: cartId } }, body: { lines } })
    : await api.POST("/api/v1/storefront/{slug}/cart", { params: { path: { slug } }, body: { lines } });
  if (result.data) return { cart: result.data };
  const gone = result.response.status === 404 || result.response.status === 409;
  return { error: errorMessage(result.error), gone };
}

/** Reads a cart; `gone` when it no longer exists or was already checked out. */
export async function loadCart(cartId: string): Promise<CartResult> {
  const result = await backend().GET("/api/v1/carts/{id}", {
    params: { path: { id: cartId } },
    cache: "no-store",
  });
  if (result.data) {
    if (result.data.status !== "OPEN") return { error: "This order was already placed.", gone: true };
    return { cart: result.data };
  }
  return { error: errorMessage(result.error), gone: result.response.status === 404 };
}

/** Prices the cart for a delivery option and, optionally, a map location (ORD-04, STF-02). */
export async function quoteCart(
  cartId: string,
  deliveryOption: "SAME_DAY" | "EXPRESS",
  location?: { latitude: number; longitude: number },
): Promise<{ readonly quote: Quote } | { readonly error: string }> {
  const result = await backend().POST("/api/v1/carts/{id}/quote", {
    params: { path: { id: cartId } },
    body: { deliveryOption, ...location },
  });
  return result.data ? { quote: result.data } : { error: errorMessage(result.error) };
}
