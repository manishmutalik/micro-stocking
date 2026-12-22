// The parts of Shopify's app framework (@shopify/shopify-api) this app uses: session tokens from App Bridge,
// token exchange for the store's offline access token, and webhook signatures (SHP-01). Kept behind an
// interface so tests can run without Shopify.
import "@shopify/shopify-api/adapters/node";
import { createHmac, timingSafeEqual } from "node:crypto";
import type { IncomingMessage, ServerResponse } from "node:http";
import { ApiVersion, RequestedTokenType, shopifyApi } from "@shopify/shopify-api";
import type { AppConfig } from "./config.ts";

/** What the server needs from Shopify. */
export interface ShopifyGateway {
  /** The store a verified App Bridge session token belongs to. Throws if the token isn't valid. */
  shopFromSessionToken(token: string): Promise<string>;
  /**
   * Exchanges a session token for the store's offline access token (Shopify managed install). Always the
   * expiring kind with a refresh token: Shopify refuses non-expiring tokens for new apps (ADR 0018).
   */
  offlineToken(shop: string, sessionToken: string): Promise<OfflineToken>;
  /** True when a webhook request carries Shopify's signature over [rawBody] and its headers. */
  validWebhook(rawBody: string, req: IncomingMessage, res: ServerResponse): Promise<boolean>;
}

/** An expiring offline access token and the refresh token that renews it (ISO times). */
export interface OfflineToken {
  accessToken: string;
  scope: string;
  expiresAt: string | null;
  refreshToken: string | null;
  refreshTokenExpiresAt: string | null;
}

/** Shopify's HMAC (base64 SHA-256 under the client secret), compared in constant time. */
export function validHmac(rawBody: Buffer, signature: string | undefined, secret: string): boolean {
  if (!signature || !secret) return false;
  const expected = Buffer.from(createHmac("sha256", secret).update(rawBody).digest("base64"));
  const given = Buffer.from(signature);
  return expected.length === given.length && timingSafeEqual(expected, given);
}

/** The real gateway, using Shopify's library. */
export function shopifyGateway(config: AppConfig): ShopifyGateway {
  const url = new URL(config.appUrl);
  const shopify = shopifyApi({
    apiKey: config.apiKey,
    apiSecretKey: config.apiSecret,
    scopes: config.scopes,
    hostName: url.host,
    hostScheme: url.protocol === "http:" ? "http" : "https",
    apiVersion: ApiVersion.October26,
    isEmbeddedApp: true,
  });
  return {
    async shopFromSessionToken(token) {
      const payload = await shopify.session.decodeSessionToken(token);
      return new URL(payload.dest).hostname;
    },
    async offlineToken(shop, sessionToken) {
      const { session } = await shopify.auth.tokenExchange({
        shop,
        sessionToken,
        requestedTokenType: RequestedTokenType.OfflineAccessToken,
        expiring: true,
      });
      if (!session.accessToken) throw new Error("Shopify returned no access token");
      return {
        accessToken: session.accessToken,
        scope: session.scope ?? "",
        expiresAt: session.expires?.toISOString() ?? null,
        refreshToken: session.refreshToken ?? null,
        refreshTokenExpiresAt: session.refreshTokenExpires?.toISOString() ?? null,
      };
    },
    async validWebhook(rawBody, req, res) {
      const result = await shopify.webhooks.validate({ rawBody, rawRequest: req, rawResponse: res });
      return result.valid;
    },
  };
}
