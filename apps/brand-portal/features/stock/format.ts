/**
 * Display helpers for the stock pages.
 *
 * Feature: stock. App: Brand portal.
 */

/** Formats an ISO date as "24 Jan 2028" (India time). */
export function formatDate(iso: string): string {
  return new Intl.DateTimeFormat("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}
