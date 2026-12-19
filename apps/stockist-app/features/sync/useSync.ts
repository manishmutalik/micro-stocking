/**
 * Runs the upload queue in the background while the app is open: every 15 seconds, when the app comes
 * back to the foreground, and right after new work is saved. Screens read the queue's state from it.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01.
 */
import { useCallback, useEffect, useState } from "react";
import { AppState } from "react-native";
import { backendUrl } from "../apply/session";
import { enqueue, processQueue, retryAll, subscribe, type Job, type JobKind } from "./queue";
import type { SavedPhoto } from "./photos";

const INTERVAL_MS = 15_000;

/** What screens need from the queue. */
export interface Sync {
  readonly jobs: readonly Job[];
  /** True after the last attempt found no network. */
  readonly offline: boolean;
  /** Saves work and starts uploading it. */
  readonly save: (
    kind: JobKind,
    targetId: string,
    body: Record<string, unknown>,
    photo?: SavedPhoto,
  ) => Promise<void>;
  /** Retries everything now. */
  readonly retry: () => Promise<void>;
}

/** The queue, kept running for [token]. */
export function useSync(token: string | undefined): Sync {
  const [jobs, setJobs] = useState<readonly Job[]>([]);
  const [offline, setOffline] = useState(false);

  const run = useCallback(async () => {
    await processQueue(token);
    const online = await fetch(`${backendUrl}/api/v1/system/status`)
      .then((r) => r.ok)
      .catch(() => false);
    setOffline(!online);
  }, [token]);

  useEffect(() => subscribe(setJobs), []);

  useEffect(() => {
    void run();
    const timer = setInterval(() => void run(), INTERVAL_MS);
    const listener = AppState.addEventListener("change", (state) => {
      if (state === "active") void run();
    });
    return () => {
      clearInterval(timer);
      listener.remove();
    };
  }, [run]);

  const save = useCallback(
    async (kind: JobKind, targetId: string, body: Record<string, unknown>, photo?: SavedPhoto) => {
      await enqueue(kind, targetId, body, photo);
      void run();
    },
    [run],
  );

  const retry = useCallback(async () => {
    await retryAll();
    await run();
  }, [run]);

  return { jobs, offline, save, retry };
}
