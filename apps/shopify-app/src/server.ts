/**
 * Shopify app (Module 9, Shopify-facing part). Shopify talks to this app; the app checks every request is
 * really from Shopify and passes it to the backend, which owns connections, matching, orders, stock and
 * tracking:
 *
 * - `GET /`: the settings screen inside Shopify admin (embedded app).
 * - `/api/*`: the screen's calls, authenticated with App Bridge session tokens. The first call from a store
 *   exchanges the session token for the store's offline access token (Shopify managed install) and hands
 *   it to the backend.
 * - `POST /webhooks`: every webhook, signature checked (SHP-01), forwarded with its headers and exact body.
 * - `POST /carrier/rates`: delivery rates at checkout (flow 6), signature checked, answered by the backend.
 */
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { Backend } from "./backend.ts";
import type { AppConfig } from "./config.ts";
import { homePage } from "./home.ts";
import { validHmac, type ShopifyGateway } from "./shopify.ts";

const MAX_BODY = 1_000_000;

/** What the server is built from (tests pass fakes). */
export interface AppDeps {
  config: AppConfig;
  shopify: ShopifyGateway;
  backend: Backend;
  log?: (message: string) => void;
}

class HttpError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

/** Creates the app's HTTP server. */
export function createShopifyApp(deps: AppDeps): Server {
  const log = deps.log ?? ((m: string) => console.log(m));
  const withLog: AppDeps = { ...deps, log };
  return createServer((req, res) => {
    route(withLog, req, res).catch((error: unknown) => {
      const status = error instanceof HttpError ? error.status : 500;
      log(`shopify-app ${status} on ${req.method} ${req.url?.split("?")[0]}: ${String(error)}`);
      if (!res.headersSent) {
        json(res, status, {
          code: status === 401 ? "UNAUTHENTICATED" : "ERROR",
          message: error instanceof HttpError ? error.message : "Something went wrong.",
        });
      }
    });
  });
}

async function route(deps: AppDeps, req: IncomingMessage, res: ServerResponse): Promise<void> {
  const url = new URL(req.url ?? "/", "http://app.local");
  const { pathname } = url;
  if (req.method === "GET" && pathname === "/health") return json(res, 200, { status: "UP" });
  if (req.method === "GET" && (pathname === "/" || pathname === "/app")) return page(deps, res);
  if (req.method === "POST" && pathname === "/webhooks") return webhook(deps, req, res);
  if (req.method === "POST" && pathname === "/carrier/rates") return rates(deps, req, res);
  if (pathname.startsWith("/api/")) return api(deps, req, res, pathname.slice("/api/".length));
  json(res, 404, { code: "NOT_FOUND", message: "Not found" });
}

// The embedded screen. Shopify admin frames it, so it allows framing by the store's admin only.
function page(deps: AppDeps, res: ServerResponse) {
  res.writeHead(200, {
    "content-type": "text/html; charset=utf-8",
    "content-security-policy": "frame-ancestors https://*.myshopify.com https://admin.shopify.com;",
  });
  res.end(homePage(deps.config.apiKey));
}

// SHP-01: only webhooks signed by Shopify reach the backend (which checks the signature again).
async function webhook(deps: AppDeps, req: IncomingMessage, res: ServerResponse) {
  const raw = await readBody(req);
  if (!(await deps.shopify.validWebhook(raw.toString("utf8"), req, res)))
    throw new HttpError(401, "Invalid webhook signature");
  const forwarded = await deps.backend.call("POST", "webhooks", new Uint8Array(raw), {
    "X-Shopify-Topic": header(req, "x-shopify-topic"),
    "X-Shopify-Shop-Domain": header(req, "x-shopify-shop-domain"),
    "X-Shopify-Webhook-Id": header(req, "x-shopify-webhook-id"),
    "X-Shopify-Hmac-Sha256": header(req, "x-shopify-hmac-sha256"),
  });
  // A non-2xx answer makes Shopify retry later, which is what we want if the backend is down.
  json(res, forwarded.status >= 500 ? 503 : forwarded.status, forwarded.body);
}

// Flow 6: Shopify asks for rates at checkout and waits a few seconds; no rates means "the brand's own shipping".
async function rates(deps: AppDeps, req: IncomingMessage, res: ServerResponse) {
  const raw = await readBody(req);
  const signature = header(req, "x-shopify-hmac-sha256");
  if (!validHmac(raw, signature, deps.config.apiSecret)) throw new HttpError(401, "Invalid signature");
  try {
    const answer = await deps.backend.call("POST", "rates", new Uint8Array(raw), {
      "X-Shopify-Shop-Domain": header(req, "x-shopify-shop-domain"),
      "X-Shopify-Hmac-Sha256": signature,
    });
    json(res, 200, answer.status === 200 ? answer.body : { rates: [] });
  } catch {
    json(res, 200, { rates: [] });
  }
}

// The settings screen's calls: the App Bridge session token says which store is asking.
async function api(deps: AppDeps, req: IncomingMessage, res: ServerResponse, path: string) {
  const token = (req.headers.authorization ?? "").replace(/^Bearer\s+/i, "");
  if (!token) throw new HttpError(401, "Please open the app from Shopify admin.");
  let shop: string;
  try {
    shop = await deps.shopify.shopFromSessionToken(token);
  } catch {
    throw new HttpError(401, "Your Shopify session expired. Please reload the app.");
  }
  const store = `shops/${encodeURIComponent(shop)}`;
  const body = req.method === "GET" ? undefined : JSON.parse((await readBody(req)).toString("utf8") || "{}");
  const call = (method: string, target: string, payload?: unknown) =>
    deps.backend.call(method, target, payload);

  const routes: Record<string, () => Promise<{ status: number; body: unknown }>> = {
    "GET connection": () => connection(deps, shop, token),
    "POST link": () => call("POST", `${store}/link`, body),
    "GET variants": () => call("GET", `${store}/variants`),
    "PUT variants/mapping": () => call("PUT", `${store}/variants/mapping`, body),
    "POST products/sync": () => call("POST", `${store}/products/sync`),
    "PUT delivery-options": () => call("PUT", `${store}/delivery-options`, body),
    "GET locations": () => call("GET", `${store}/locations`),
    "PUT locations": () => call("PUT", `${store}/locations`, body),
  };
  const handler = routes[`${req.method} ${path}`];
  if (!handler) throw new HttpError(404, "Not found");
  const answer = await handler();
  deps.log?.(`shopify-app ${req.method} /api/${path} for ${shop}: backend ${answer.status}`);
  json(res, answer.status, answer.body);
}

// The store's connection. A store the backend has never seen (or saw uninstall) has just installed the app:
// exchange the session token for its offline access token and record the install first.
async function connection(deps: AppDeps, shop: string, sessionToken: string) {
  const store = `shops/${encodeURIComponent(shop)}`;
  const first = await deps.backend.call("GET", store);
  const known = first.body as { status?: string; needsToken?: boolean } | null;
  // needsToken: the backend's token can't be renewed (an old non-expiring one, or its refresh token ran out).
  if (first.status !== 404 && known?.status !== "INACTIVE" && !known?.needsToken) return first;
  const token = await deps.shopify.offlineToken(shop, sessionToken);
  deps.log?.(`shopify-app new token for ${shop} (scopes: ${token.scope})`);
  const installed = await deps.backend.call("POST", "installs", {
    shop,
    accessToken: token.accessToken,
    scopes: token.scope,
    expiresAt: token.expiresAt,
    refreshToken: token.refreshToken,
    refreshTokenExpiresAt: token.refreshTokenExpiresAt,
  });
  if (installed.status >= 300) return installed;
  return deps.backend.call("GET", store);
}

function header(req: IncomingMessage, name: string): string {
  const value = req.headers[name];
  return Array.isArray(value) ? (value[0] ?? "") : (value ?? "");
}

async function readBody(req: IncomingMessage): Promise<Buffer> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req) {
    size += (chunk as Buffer).length;
    if (size > MAX_BODY) throw new HttpError(413, "Request too large");
    chunks.push(chunk as Buffer);
  }
  return Buffer.concat(chunks);
}

function json(res: ServerResponse, status: number, body: unknown) {
  res.writeHead(status, { "content-type": "application/json" });
  res.end(JSON.stringify(body ?? {}));
}
