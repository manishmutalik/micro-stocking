// Tests for the fake payment gateway: idempotent orders, payment outcomes, refunds, signed webhooks.
import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import { sign } from "../src/http.ts";
import { createFakePaymentGateway } from "../src/server.ts";

const received: { body: string; signature: string | undefined }[] = [];
let gateway: Server;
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
  gateway = createFakePaymentGateway({
    webhookUrl: `http://127.0.0.1:${(hook.address() as AddressInfo).port}/`,
    webhookSecret: "s3cret",
  });
  await new Promise<void>((r) => gateway.listen(0, r));
  base = `http://127.0.0.1:${(gateway.address() as AddressInfo).port}`;
});

after(() => {
  gateway.close();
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

test("creating an order twice with one key returns the same order", async () => {
  const a = await json(post("/v1/orders", { amountPaise: 17900 }, { "idempotency-key": "o1" }));
  const b = await json(post("/v1/orders", { amountPaise: 17900 }, { "idempotency-key": "o1" }));
  assert.equal(a.orderId, b.orderId);
});

test("refuses amounts that are not whole paise (PAY-01)", async () => {
  assert.equal((await post("/v1/orders", { amountPaise: 179.5 }, { "idempotency-key": "o2" })).status, 400);
});

test("a successful payment is captured and announced with a signed webhook", async () => {
  const order = await json(post("/v1/orders", { amountPaise: 25000 }, { "idempotency-key": "o3" }));
  const payment = await json(post(`/v1/orders/${order.orderId}/pay`, { method: "upi" }));
  assert.equal(payment.status, "CAPTURED");
  const event = received.find((r) => JSON.parse(r.body).data?.paymentId === payment.paymentId);
  assert.ok(event);
  assert.equal(JSON.parse(event.body).type, "payment.captured");
  assert.equal(event.signature, sign("s3cret", event.body));
});

test("a failed payment is reported as failed", async () => {
  const order = await json(post("/v1/orders", { amountPaise: 25000 }, { "idempotency-key": "o4" }));
  const payment = await json(post(`/v1/orders/${order.orderId}/pay`, { outcome: "failure" }));
  assert.equal(payment.status, "FAILED");
});

test("refunds never exceed the captured amount", async () => {
  const order = await json(post("/v1/orders", { amountPaise: 10000 }, { "idempotency-key": "o5" }));
  const payment = await json(post(`/v1/orders/${order.orderId}/pay`));
  const refund = await post(
    `/v1/payments/${payment.paymentId}/refunds`,
    { amountPaise: 5900 },
    { "idempotency-key": "r1" },
  );
  assert.equal(refund.status, 201);
  const tooMuch = await post(
    `/v1/payments/${payment.paymentId}/refunds`,
    { amountPaise: 5000 },
    { "idempotency-key": "r2" },
  );
  assert.equal(tooMuch.status, 400);
});
