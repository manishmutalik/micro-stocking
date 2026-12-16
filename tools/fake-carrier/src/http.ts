/**
 * Tiny HTTP helpers shared by the fake server (no framework, so it starts in milliseconds).
 * Tool: fake-carrier.
 */
import { createHmac } from "node:crypto";
import type { IncomingMessage, ServerResponse } from "node:http";

/** Reads a JSON request body; an empty body is `{}`. */
export async function readJson(req: IncomingMessage): Promise<Record<string, unknown>> {
  const chunks: Buffer[] = [];
  for await (const chunk of req) chunks.push(chunk as Buffer);
  const text = Buffer.concat(chunks).toString("utf8");
  return text ? (JSON.parse(text) as Record<string, unknown>) : {};
}

/** Writes a JSON response. */
export function sendJson(res: ServerResponse, status: number, body: unknown): void {
  res.writeHead(status, { "content-type": "application/json" });
  res.end(JSON.stringify(body));
}

/** HMAC-SHA256 hex signature of a webhook body, checked by the backend adapter. */
export function sign(secret: string, body: string): string {
  return createHmac("sha256", secret).update(body).digest("hex");
}

/** Posts a signed webhook; failures are logged, never thrown (the backend may not be running). */
export async function deliverWebhook(
  url: string | undefined,
  secret: string,
  eventId: string,
  payload: unknown,
): Promise<void> {
  if (!url) return;
  const body = JSON.stringify(payload);
  try {
    await fetch(url, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-fake-signature": sign(secret, body),
        "x-fake-event-id": eventId,
      },
      body,
    });
  } catch (error) {
    console.warn(`webhook to ${url} failed: ${(error as Error).message}`);
  }
}
