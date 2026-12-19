/**
 * A small key-value store that survives app restarts: SQLite on the phone, browser storage on web
 * (local development only). Holds the offline caches and the upload queue.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01 (everything is saved on the phone first).
 */
import { backend } from "./backend";

/** Reads and parses a JSON value, or returns `fallback`. */
export async function readJson<T>(key: string, fallback: T): Promise<T> {
  const raw = await backend.getItem(key);
  if (!raw) return fallback;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

/** Saves a JSON value. */
export async function writeJson(key: string, value: unknown): Promise<void> {
  await backend.setItem(key, JSON.stringify(value));
}

/** Deletes a value. */
export async function remove(key: string): Promise<void> {
  await backend.removeItem(key);
}
