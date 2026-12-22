/**
 * Offline copies of what the stockist needs to keep working without internet: deliveries to receive,
 * the open stock count and the count's progress. Screens show the cached copy at once and refresh it
 * when the network is back.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01.
 */
import type { components } from "@microstock/api-client";
import { readJson, remove, writeJson } from "./storage";

/** A delivery as the backend sends it. */
export type Note = components["schemas"]["InboundNoteView"];
/** A stock count as the backend sends it. */
export type Count = components["schemas"]["StockCountView"];
/** An order (or part of one) to pack, as the backend sends it. */
export type PackOrder = components["schemas"]["PickListOrderView"];
/** A trip the rider collects, as the backend sends it. */
export type Pickup = components["schemas"]["PickupView"];

/** One month's pay, as the backend sends it. */
export type EarningsMonth = components["schemas"]["EarningsView"];

/** The signed-in stockist, kept so the app opens straight to home, even offline. */
export interface StockistSession {
  readonly token: string;
  readonly stockistId: string;
  readonly name: string;
  readonly language: "en" | "hi" | "mr";
}

/** What the stockist recorded for one scanned carton. Batch and expiry only when corrected. */
export interface CartonEntry {
  readonly labelCode: string;
  readonly receivedUnits: number;
  readonly damagedUnits: number;
  readonly batchNumber?: string;
  readonly expiryDate?: string;
}

/** Saved copies, by subject. */
export const cache = {
  session: () => readJson<StockistSession | null>("stockist_session", null),
  saveSession: (s: StockistSession) => writeJson("stockist_session", s),
  clearSession: () => remove("stockist_session"),
  notes: () => readJson<Note[]>("cached_notes", []),
  saveNotes: (notes: Note[]) => writeJson("cached_notes", notes),
  count: () => readJson<Count | null>("cached_count", null),
  saveCount: (count: Count | null) => writeJson("cached_count", count),
  /** Units counted so far, by batch ID, for the open count. */
  countProgress: (countId: string) => readJson<Record<string, number>>(`count_progress_${countId}`, {}),
  saveCountProgress: (countId: string, progress: Record<string, number>) =>
    writeJson(`count_progress_${countId}`, progress),
  /** What has been scanned so far on a delivery, by label code. */
  receiveProgress: (noteId: string) =>
    readJson<Record<string, CartonEntry>>(`receive_progress_${noteId}`, {}),
  saveReceiveProgress: (noteId: string, progress: Record<string, CartonEntry>) =>
    writeJson(`receive_progress_${noteId}`, progress),
  /** Deliveries finished on the phone but maybe not uploaded yet, so they leave the list at once. */
  doneNotes: () => readJson<string[]>("done_notes", []),
  markNoteDone: async (id: string) =>
    writeJson("done_notes", [...(await readJson<string[]>("done_notes", [])), id]),
  packList: () => readJson<PackOrder[]>("cached_pack_list", []),
  savePackList: (orders: PackOrder[]) => writeJson("cached_pack_list", orders),
  pickups: () => readJson<Pickup[]>("cached_pickups", []),
  savePickups: (pickups: Pickup[]) => writeJson("cached_pickups", pickups),
  /** The last copy of a month's earnings (`YYYY-MM`), kept per stockist because a phone can be shared. */
  earnings: (stockistId: string, month: string) =>
    readJson<EarningsMonth | undefined>(`earnings_${stockistId}_${month}`, undefined),
  saveEarnings: (earnings: EarningsMonth) =>
    writeJson(`earnings_${earnings.stockistId}_${earnings.month}`, earnings),
  /** Packs and handovers done on the phone but maybe not uploaded yet, by assignment or trip ID. */
  doneWork: () => readJson<string[]>("done_dispatch", []),
  markWorkDone: async (id: string) =>
    writeJson("done_dispatch", [...(await readJson<string[]>("done_dispatch", [])), id]),
};
