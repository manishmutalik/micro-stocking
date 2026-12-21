/**
 * The upload queue (STK-01): every receive, count, pack and handover is saved on the phone first and uploaded in the
 * background; uploads retry until the server confirms them. Each job carries an idempotency key, so a
 * retry after a dropped connection is never recorded twice (ADR 0007).
 *
 * A job: upload the photo (if any) → post the record with `Idempotency-Key` → delete the job. Network
 * failures and server errors (5xx, 429) retry with growing waits; a refusal (other 4xx) stops the job
 * and shows "please call ops", because retrying would fail the same way.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01.
 */
import { backendUrl, messageOf } from "../apply/session";
import { forgetPhoto, type SavedPhoto } from "./photos";
import { readJson, writeJson } from "./storage";

const QUEUE_KEY = "upload_queue";

/** What a job uploads: a received delivery, a stock count, a packed order or a handover to the rider. */
export type JobKind = "receive" | "count" | "packed" | "handover";

const PATHS: Record<JobKind, (id: string) => string> = {
  receive: (id) => `/api/v1/inbound-notes/${id}/receive`,
  count: (id) => `/api/v1/stock-counts/${id}/submit`,
  packed: (id) => `/api/v1/packs/${id}/packed`,
  handover: (id) => `/api/v1/trips/${id}/handover`,
};

/** One saved piece of work waiting to upload. */
export interface Job {
  readonly id: string;
  readonly kind: JobKind;
  /** The inbound note or stock count it belongs to. */
  readonly targetId: string;
  /** Request body; `photoKey` is filled in once the photo is uploaded. */
  readonly body: Record<string, unknown>;
  readonly photo?: SavedPhoto;
  readonly photoKey?: string;
  readonly attempts: number;
  readonly nextTryAt: number;
  /** Set when the server refused the job; it then waits for ops. */
  readonly refused?: string;
}

type Listener = (jobs: readonly Job[]) => void;
const listeners = new Set<Listener>();
let running: Promise<void> | undefined;

/** The saved jobs. */
export function loadJobs(): Promise<Job[]> {
  return readJson<Job[]>(QUEUE_KEY, []);
}

async function save(jobs: Job[]): Promise<void> {
  await writeJson(QUEUE_KEY, jobs);
  listeners.forEach((l) => l(jobs));
}

/** Calls `listener` whenever the queue changes; returns the unsubscribe function. */
export function subscribe(listener: Listener): () => void {
  listeners.add(listener);
  void loadJobs().then(listener);
  return () => listeners.delete(listener);
}

/** Saves a job; it uploads on the next {@link processQueue}. */
export async function enqueue(
  kind: JobKind,
  targetId: string,
  body: Record<string, unknown>,
  photo?: SavedPhoto,
) {
  const id = `${kind}-${targetId}-${Date.now()}`;
  const jobs = await loadJobs();
  await save([...jobs, { id, kind, targetId, body, photo, attempts: 0, nextTryAt: 0 }]);
}

/** Uploads every due job once (one run at a time). Safe to call often. */
export function processQueue(token: string | undefined, now = Date.now()): Promise<void> {
  if (!token) return Promise.resolve();
  running ??= runOnce(token, now).finally(() => {
    running = undefined;
  });
  return running;
}

/** Makes refused and waiting jobs due again (the "Try again now" button). */
export async function retryAll(): Promise<void> {
  const jobs = await loadJobs();
  await save(jobs.map((j) => ({ ...j, nextTryAt: 0, refused: undefined })));
}

async function runOnce(token: string, now: number): Promise<void> {
  for (const job of await loadJobs()) {
    if (job.refused || job.nextTryAt > now) continue;
    const outcome = await attempt(job, token);
    const jobs = await loadJobs();
    if (outcome.kind === "done") {
      if (job.photo) forgetPhoto(job.photo);
      await save(jobs.filter((j) => j.id !== job.id));
    } else {
      await save(jobs.map((j) => (j.id === job.id ? next(j, outcome) : j)));
      if (outcome.kind === "offline") return; // no point trying the rest now
    }
  }
}

type Outcome =
  | { kind: "done" }
  | { kind: "offline" }
  | { kind: "retry"; photoKey?: string }
  | { kind: "refused"; message: string; photoKey?: string };

const RETRY_WAITS_MS = [5_000, 15_000, 60_000, 5 * 60_000];

function next(job: Job, outcome: Exclude<Outcome, { kind: "done" }>): Job {
  const wait = RETRY_WAITS_MS[Math.min(job.attempts, RETRY_WAITS_MS.length - 1)] ?? 0;
  return {
    ...job,
    photoKey: ("photoKey" in outcome ? outcome.photoKey : undefined) ?? job.photoKey,
    attempts: job.attempts + 1,
    nextTryAt: Date.now() + wait,
    refused: outcome.kind === "refused" ? outcome.message : undefined,
  };
}

async function attempt(job: Job, token: string): Promise<Outcome> {
  let photoKey = job.photoKey;
  if (job.photo && !photoKey) {
    const uploaded = await uploadPhoto(job.photo, token);
    if (uploaded.kind !== "done") return uploaded;
    photoKey = uploaded.key;
  }
  const path = PATHS[job.kind](job.targetId);
  const response = await fetch(`${backendUrl}${path}`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
      "content-type": "application/json",
      "Idempotency-Key": job.id,
    },
    body: JSON.stringify(photoKey ? { ...job.body, photoKey } : job.body),
  }).catch(() => undefined);
  if (!response) return { kind: "offline" };
  if (response.ok) return { kind: "done" };
  if (response.status >= 500 || response.status === 429 || response.status === 401)
    return { kind: "retry", photoKey };
  return { kind: "refused", message: messageOf(await response.json().catch(() => undefined), ""), photoKey };
}

async function uploadPhoto(
  photo: SavedPhoto,
  token: string,
): Promise<{ kind: "done"; key: string } | Exclude<Outcome, { kind: "done" }>> {
  const body = new FormData();
  if (photo.uri.startsWith("data:")) {
    body.append("file", await (await fetch(photo.uri)).blob(), "shelf.jpg");
  } else {
    // React Native's FormData takes a file descriptor object instead of a Blob.
    body.append("file", { uri: photo.uri, name: "shelf.jpg", type: photo.mimeType } as unknown as Blob);
  }
  const response = await fetch(`${backendUrl}/api/v1/stock-photos`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}` },
    body,
  }).catch(() => undefined);
  if (!response) return { kind: "offline" };
  if (response.ok) return { kind: "done", key: ((await response.json()) as { key: string }).key };
  if (response.status >= 500 || response.status === 429 || response.status === 401) return { kind: "retry" };
  return { kind: "refused", message: messageOf(await response.json().catch(() => undefined), "") };
}
