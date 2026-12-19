/**
 * Raw storage in the browser (local development only): `localStorage`. Phones use
 * `backend.native.ts` (SQLite).
 *
 * Feature: sync. App: Stockist app. Rules: STK-01.
 */

/** The browser's key-value store. */
export const backend = {
  getItem: async (key: string): Promise<string | null> => globalThis.localStorage?.getItem(key) ?? null,
  setItem: async (key: string, value: string): Promise<void> => globalThis.localStorage?.setItem(key, value),
  removeItem: async (key: string): Promise<void> => globalThis.localStorage?.removeItem(key),
};
