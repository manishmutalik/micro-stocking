// Tests for the fake carrier: idempotent booking, status flow and signed webhooks (DLV-03).
import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import { sign } from "../src/http.ts";
import { createFakeCarrier } from "../src/server.ts";

const received: { body: string; signature: string | undefined }[] = [];
let carrier: Server;
let hook: Server;
let base = "";

before(async () => {
  hook = createServer((req, res) => {
    let body = "";
    req.on("data", (c) => (body += c));
    req.on("end", () => {
      received.push({ body, signature: req.headers["x-fake-signature"] as string | undefined });
      res.end();
    });
  });
  await new Promise<void>((r) => hook.listen(0, r));
  const hookUrl = `http://127.0.0.1:${(hook.address() as AddressInfo).port}/`;
  carrier = createFakeCarrier({
    basePricePaise: 6000,
    perDropPaise: 1500,
    webhookUrl: hookUrl,
    webhookSecret: "s3cret",
  });
  await new Promise<void>((r) => carrier.listen(0, r));
  base = `http://127.0.0.1:${(carrier.address() as AddressInfo).port}`;
});

after(() => {
  carrier.close();
  hook.close();
});

/** Reads a JSON response body; tests only compare fields, so plain string-keyed records suffice. */
const json = async (response: Promise<Response>) => (await (await response).json()) as Record<string, string>;

const post = (path: string, body: unknown = {}, headers: Record<string, string> = {}) =>
  fetch(`${base}${path}`, {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(body),
  });

test("quotes a multi-drop trip", async () => {
  const quote = await json(post("/v1/quotes", { drops: [{}, {}, {}] }));
  assert.equal(quote.pricePaise, 9000);
});

test("booking twice with one idempotency key returns the same booking", async () => {
  const first = await json(post("/v1/bookings", { drops: [{}] }, { "idempotency-key": "k1" }));
  const second = await json(post("/v1/bookings", { drops: [{}] }, { "idempotency-key": "k1" }));
  assert.equal(second.bookingId, first.bookingId);
});

test("refuses a booking without an idempotency key", async () => {
  assert.equal((await post("/v1/bookings", {})).status, 400);
});

test("advancing a booking sends a signed webhook for each status", async () => {
  const booking = await json(post("/v1/bookings", {}, { "idempotency-key": "k2" }));
  await post(`/v1/bookings/${booking.bookingId}/advance`);
  await post(`/v1/bookings/${booking.bookingId}/advance`);
  const final = await json(post(`/v1/bookings/${booking.bookingId}/advance`));
  assert.equal(final.status, "DELIVERED");
  const mine = received.filter((r) => JSON.parse(r.body).bookingId === booking.bookingId);
  assert.deepEqual(
    mine.map((r) => JSON.parse(r.body).status),
    ["PICKED_UP", "OUT_FOR_DELIVERY", "DELIVERED"],
  );
  for (const r of mine) assert.equal(r.signature, sign("s3cret", r.body));
});

test("a failed delivery can be simulated", async () => {
  const booking = await json(post("/v1/bookings", {}, { "idempotency-key": "k3" }));
  const failed = await json(post(`/v1/bookings/${booking.bookingId}/advance?to=FAILED`));
  assert.equal(failed.status, "FAILED");
});
