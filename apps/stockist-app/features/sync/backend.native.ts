/**
 * Raw storage on the phone: SQLite through `expo-sqlite/kv-store`. The web build uses
 * `backend.ts` instead (Metro picks `.native.ts` on phones), so the browser never loads SQLite's
 * WebAssembly.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01.
 */
import Storage from "expo-sqlite/kv-store";

/** The phone's key-value store. */
export const backend = {
  getItem: (key: string): Promise<string | null> => Storage.getItem(key),
  setItem: (key: string, value: string): Promise<void> => Storage.setItem(key, value),
  removeItem: (key: string): Promise<void> => Storage.removeItem(key),
};
