/**
 * Loads the stockist's orders to pack and today's pickups, keeping copies on the phone so the pack and
 * handover screens open offline (STK-01). Work finished on the phone leaves the lists at once, even
 * before it uploads.
 *
 * Features: pack, handover. App: Stockist app. Rules: STK-01.
 */
import { api } from "../apply/session";
import { cache, type PackOrder, type Pickup, type StockistSession } from "../sync/cache";

/** Refreshes the pick list and pickups (today's and tomorrow's) when online; returns what to show. */
export async function loadDispatch(
  session: StockistSession,
): Promise<{ toPack: PackOrder[]; packed: PackOrder[]; pickups: Pickup[] }> {
  const client = api(session.token);
  const [list, pickups] = await Promise.all([
    client
      .GET("/api/v1/stockists/{stockistId}/pick-list", {
        params: { path: { stockistId: session.stockistId } },
      })
      .catch(() => undefined),
    client
      .GET("/api/v1/stockists/{stockistId}/pickups", {
        params: { path: { stockistId: session.stockistId } },
      })
      .catch(() => undefined),
  ]);
  if (list?.data) await cache.savePackList(list.data);
  if (pickups?.data) await cache.savePickups(pickups.data);
  const done = await cache.doneWork();
  const orders = await cache.packList();
  return {
    toPack: orders.filter((o) => o.status === "ASSIGNED" && !done.includes(o.assignmentId)),
    packed: orders.filter((o) => o.status === "PACKED" || done.includes(o.assignmentId)),
    pickups: (await cache.pickups()).filter((p) => ["PLANNED", "BOOKED", "PICKED_UP"].includes(p.status)),
  };
}

/** "5:00 pm" from an ISO instant, in the phone's time zone. */
export function timeOf(iso: string): string {
  return new Date(iso).toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit" });
}

/** A carrier's name from its code ("porter" → "Porter"; the demo carrier is "Test carrier"). */
export function carrierName(code: string): string {
  return code === "fake" ? "Test carrier" : code.charAt(0).toUpperCase() + code.slice(1);
}
