// The Shopify app checks every request is from Shopify (SHP-01) and passes it to the backend unchanged.
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Backend } from "../src/backend.ts";
import { configFromEnv } from "../src/config.ts";
import { escapeHtml } from "../src/home.ts";
import { createShopifyApp } from "../src/server.ts";
import { validHmac, type ShopifyGateway } from "../src/shopify.ts";

const SECRET = "test-client-secret";
const SHOP = "little-ghee-farm.myshopify.com";

interface Seen {
  method: string;
  url: string;
  headers: IncomingMessage["headers"];
  body: string;
}

// A stand-in backend that records calls and answers from a table.
const seen: Seen[] = [];
let answers: Record<string, { status: number; body: unknown }[]> = {};
let backend: Server;
let app: Server;
let appUrl = "";
const exchanges: string[] = [];

const gateway: ShopifyGateway = {
  async shopFromSessionToken(token) {
    if (token !== "good-session-token") throw new Error("bad token");
    return SHOP;
  },
  async offlineToken(shop, sessionToken) {
    exchanges.push(`${shop}:${sessionToken}`);
    return {
      accessToken: "shpat_offline",
      scope: "read_products,write_inventory",
      expiresAt: "2026-12-22T08:00:00.000Z",
      refreshToken: "shprt_refresh",
      refreshTokenExpiresAt: "2027-03-22T07:00:00.000Z",
    };
  },
  async validWebhook(rawBody, req) {
    return validHmac(Buffer.from(rawBody), req.headers["x-shopify-hmac-sha256"] as string, SECRET);
  },
};

function only<T>(items: T[]): T {
  assert.equal(items.length, 1, `expected one call, got ${items.length}`);
  return items[0] as T;
}

const sign = (body: string) => createHmac("sha256", SECRET).update(body).digest("base64");

before(async () => {
  backend = createServer(async (req, res) => {
    let body = "";
    for await (const chunk of req) body += chunk;
    seen.push({ method: req.method ?? "", url: req.url ?? "", headers: req.headers, body });
    const key = `${req.method} ${req.url}`;
    const answer = answers[key]?.shift() ?? { status: 200, body: { ok: true } };
    res.writeHead(answer.status, { "content-type": "application/json" });
    res.end(JSON.stringify(answer.body));
  });
  await new Promise<void>((r) => backend.listen(0, r));
  const backendUrl = `http://127.0.0.1:${(backend.address() as AddressInfo).port}`;
  const config = {
    ...configFromEnv({}),
    apiKey: "client-id-123",
    apiSecret: SECRET,
    backendUrl,
    backendSecret: "app-secret",
  };
  app = createShopifyApp({
    config,
    shopify: gateway,
    backend: new Backend(backendUrl, "app-secret"),
    log: () => {},
  });
  await new Promise<void>((r) => app.listen(0, r));
  appUrl = `http://127.0.0.1:${(app.address() as AddressInfo).port}`;
});

after(() => {
  app.close();
  backend.close();
});

beforeEach(() => {
  seen.length = 0;
  exchanges.length = 0;
  answers = {};
});

test("answers /health", async () => {
  const res = await fetch(`${appUrl}/health`);
  assert.deepEqual(await res.json(), { status: "UP" });
});

test("serves the embedded settings screen, framable only by Shopify admin", async () => {
  const res = await fetch(`${appUrl}/?shop=${SHOP}&host=abc`);
  const html = await res.text();
  assert.match(html, /<meta name="shopify-api-key" content="client-id-123" \/>/);
  assert.match(html, /cdn\.shopify\.com\/shopifycloud\/app-bridge\.js/);
  assert.match(
    res.headers.get("content-security-policy") ?? "",
    /frame-ancestors https:\/\/\*\.myshopify\.com https:\/\/admin\.shopify\.com/,
  );
  assert.equal(escapeHtml(`<b>"x"</b>`), "&lt;b&gt;&quot;x&quot;&lt;/b&gt;");
});

test("SHP-01 forwards a signed webhook with its headers and exact body", async () => {
  const body = `{"id":5512345,"name":"#1042", "financial_status":"paid"}`;
  answers["POST /api/v1/shopify/app/webhooks"] = [
    { status: 200, body: { processed: true, duplicate: false, outcome: "IMPORTED" } },
  ];
  const res = await fetch(`${appUrl}/webhooks`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "x-shopify-topic": "orders/create",
      "x-shopify-shop-domain": SHOP,
      "x-shopify-webhook-id": "wh-1",
      "x-shopify-hmac-sha256": sign(body),
    },
    body,
  });
  assert.equal(res.status, 200);
  const call = only(seen);
  assert.equal(call.url, "/api/v1/shopify/app/webhooks");
  assert.equal(call.body, body);
  assert.equal(call.headers["x-microstock-app-secret"], "app-secret");
  assert.equal(call.headers["x-shopify-webhook-id"], "wh-1");
  assert.equal(call.headers["x-shopify-topic"], "orders/create");
  assert.equal(call.headers["x-shopify-hmac-sha256"], sign(body));
});

test("SHP-01 refuses an unsigned or tampered webhook without calling the backend", async () => {
  const res = await fetch(`${appUrl}/webhooks`, {
    method: "POST",
    headers: {
      "x-shopify-topic": "orders/create",
      "x-shopify-shop-domain": SHOP,
      "x-shopify-webhook-id": "wh-2",
      "x-shopify-hmac-sha256": sign("{}"),
    },
    body: `{"id":1}`,
  });
  assert.equal(res.status, 401);
  assert.equal(seen.length, 0);
});

test("a backend outage makes Shopify retry the webhook later", async () => {
  const body = `{"id":1}`;
  answers["POST /api/v1/shopify/app/webhooks"] = [{ status: 500, body: { code: "INTERNAL" } }];
  const res = await fetch(`${appUrl}/webhooks`, {
    method: "POST",
    headers: {
      "x-shopify-topic": "orders/create",
      "x-shopify-shop-domain": SHOP,
      "x-shopify-webhook-id": "wh-3",
      "x-shopify-hmac-sha256": sign(body),
    },
    body,
  });
  assert.equal(res.status, 503);
});

test("flow 6 answers Shopify's signed rate request with the backend's rates, and no rates on any trouble", async () => {
  const body = `{"rate":{"destination":{"country":"IN","postal_code":"411045"},"items":[]}}`;
  const rates = {
    rates: [
      {
        service_name: "Same-day delivery",
        service_code: "MICROSTOCK_SAME_DAY",
        total_price: "4900",
        currency: "INR",
      },
    ],
  };
  answers["POST /api/v1/shopify/app/rates"] = [
    { status: 200, body: rates },
    { status: 500, body: {} },
  ];
  const call = () =>
    fetch(`${appUrl}/carrier/rates`, {
      method: "POST",
      headers: { "x-shopify-shop-domain": SHOP, "x-shopify-hmac-sha256": sign(body) },
      body,
    });
  assert.deepEqual(await (await call()).json(), rates);
  assert.equal(only(seen).headers["x-shopify-shop-domain"], SHOP);
  assert.deepEqual(await (await call()).json(), { rates: [] });

  const forged = await fetch(`${appUrl}/carrier/rates`, {
    method: "POST",
    headers: { "x-shopify-hmac-sha256": "nope" },
    body,
  });
  assert.equal(forged.status, 401);
});

test("the settings screen needs a valid Shopify session token", async () => {
  assert.equal((await fetch(`${appUrl}/api/connection`)).status, 401);
  const bad = await fetch(`${appUrl}/api/connection`, { headers: { authorization: "Bearer forged" } });
  assert.equal(bad.status, 401);
  assert.equal(seen.length, 0);
});

test("flow 1 a store's first visit exchanges the session token and records the install", async () => {
  const store = `/api/v1/shopify/app/shops/${SHOP}`;
  answers[`GET ${store}`] = [
    { status: 404, body: { code: "NOT_FOUND" } },
    { status: 200, body: { status: "PENDING_LINK" } },
  ];
  const res = await fetch(`${appUrl}/api/connection`, {
    headers: { authorization: "Bearer good-session-token" },
  });
  assert.deepEqual(await res.json(), { status: "PENDING_LINK" });
  assert.deepEqual(exchanges, [`${SHOP}:good-session-token`]);
  const install = seen.find((s) => s.url === "/api/v1/shopify/app/installs");
  assert.deepEqual(JSON.parse(install?.body ?? "{}"), {
    shop: SHOP,
    accessToken: "shpat_offline",
    scopes: "read_products,write_inventory",
    expiresAt: "2026-12-22T08:00:00.000Z",
    refreshToken: "shprt_refresh",
    refreshTokenExpiresAt: "2027-03-22T07:00:00.000Z",
  });

  // Next visit: the backend knows the store, so no new exchange.
  seen.length = 0;
  exchanges.length = 0;
  answers[`GET ${store}`] = [{ status: 200, body: { status: "ACTIVE" } }];
  await fetch(`${appUrl}/api/connection`, { headers: { authorization: "Bearer good-session-token" } });
  assert.deepEqual(exchanges, []);

  // A store whose token can't be renewed (an old non-expiring one) gets a fresh expiring token.
  answers[`GET ${store}`] = [
    { status: 200, body: { status: "ACTIVE", needsToken: true } },
    { status: 200, body: { status: "ACTIVE", needsToken: false } },
  ];
  await fetch(`${appUrl}/api/connection`, { headers: { authorization: "Bearer good-session-token" } });
  assert.deepEqual(exchanges, [`${SHOP}:good-session-token`]);
});

test("the screen's calls go to the store's backend endpoints", async () => {
  const auth = { authorization: "Bearer good-session-token", "content-type": "application/json" };
  await fetch(`${appUrl}/api/link`, { method: "POST", headers: auth, body: `{"code":"MS-7KQ2-XH4P"}` });
  await fetch(`${appUrl}/api/variants/mapping`, {
    method: "PUT",
    headers: auth,
    body: `{"variantGid":"gid://shopify/ProductVariant/1","skuId":null}`,
  });
  await fetch(`${appUrl}/api/delivery-options`, {
    method: "PUT",
    headers: auth,
    body: `{"offerSameDay":true,"offerExpress":false}`,
  });
  await fetch(`${appUrl}/api/locations`, { headers: auth });
  assert.deepEqual(
    seen.map((s) => `${s.method} ${s.url}`),
    [
      `POST /api/v1/shopify/app/shops/${SHOP}/link`,
      `PUT /api/v1/shopify/app/shops/${SHOP}/variants/mapping`,
      `PUT /api/v1/shopify/app/shops/${SHOP}/delivery-options`,
      `GET /api/v1/shopify/app/shops/${SHOP}/locations`,
    ],
  );
  assert.deepEqual(JSON.parse(seen[0]?.body ?? "{}"), { code: "MS-7KQ2-XH4P" });
  assert.equal((await fetch(`${appUrl}/api/unknown`, { headers: auth })).status, 404);
});

test("validHmac compares Shopify's signature in constant time", () => {
  const body = Buffer.from("hello");
  assert.equal(validHmac(body, createHmac("sha256", "key").update(body).digest("base64"), "key"), true);
  assert.equal(validHmac(body, "short", "key"), false);
  assert.equal(validHmac(body, undefined, "key"), false);
  assert.equal(validHmac(body, createHmac("sha256", "").update(body).digest("base64"), ""), false);
});
