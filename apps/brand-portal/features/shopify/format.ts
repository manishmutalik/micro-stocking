/**
 * Display helpers for the Shopify page.
 *
 * Feature: shopify. App: Brand portal.
 */
import type { Status } from "@microstock/ui";

/** "24 Jan, 3:05 pm" in India time. */
export function formatWhen(iso: string): string {
  return new Intl.DateTimeFormat("en-IN", {
    day: "numeric",
    month: "short",
    hour: "numeric",
    minute: "2-digit",
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}

/** Words and colour for a Shopify order's state on our side. */
export function orderBadge(
  status: string,
  tracking: string,
  cancelled: boolean,
): { status: Status; label: string } {
  if (cancelled) return { status: "failed", label: "Cancelled on Shopify" };
  if (status !== "IMPORTED") return { status: "issue", label: "Left to you" };
  switch (tracking) {
    case "DELIVERED":
      return { status: "delivered", label: "Delivered" };
    case "FAILED":
      return { status: "failed", label: "Delivery failed" };
    case "FULFILLED":
      return { status: "picked_up", label: "On the way" };
    default:
      return { status: "paid", label: "Imported" };
  }
}

/** Plain words for each kind of entry in the sync log. */
export const syncKind: Record<string, string> = {
  INSTALL: "Installed",
  LINK: "Connected",
  PRODUCTS: "Products",
  ORDER_IN: "Order",
  STOCK_OUT: "Stock update",
  TRACKING_OUT: "Tracking",
  UNINSTALL: "Uninstalled",
  PRIVACY: "Privacy request",
  SETTINGS: "Settings",
};
