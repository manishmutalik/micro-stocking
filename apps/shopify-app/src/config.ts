// Settings of the Shopify app, read from the environment. Module 9 (Shopify-facing part).

/** Everything the app needs to talk to Shopify and to the backend. */
export interface AppConfig {
  /** Client ID of the app in the Shopify Partner dashboard (public; App Bridge needs it). */
  apiKey: string;
  /** Client secret: signs webhooks, rate requests and session tokens (SHP-01). Never sent anywhere. */
  apiSecret: string;
  /** The app's public https address, e.g. https://micro-stockist-shopify-npqr.onrender.com */
  appUrl: string;
  /** Access scopes, comma separated (must match shopify.app.toml). */
  scopes: string[];
  /** The backend's address. */
  backendUrl: string;
  /** Shared with the backend (microstock.shopify.app-secret): proves calls come from this app. */
  backendSecret: string;
}

export const DEFAULT_SCOPES = [
  "read_products",
  "read_inventory",
  "write_inventory",
  "read_locations",
  "write_locations",
  "read_orders",
  "read_merchant_managed_fulfillment_orders",
  "write_merchant_managed_fulfillment_orders",
  "write_shipping",
];

/** Reads the configuration; local defaults match the backend's `local` profile. */
export function configFromEnv(env: NodeJS.ProcessEnv = process.env): AppConfig {
  return {
    apiKey: env.SHOPIFY_API_KEY ?? "local-api-key",
    apiSecret: env.SHOPIFY_API_SECRET ?? "local-shopify-api-secret",
    appUrl: (env.SHOPIFY_APP_URL ?? "http://localhost:3003").replace(/\/$/, ""),
    scopes: env.SHOPIFY_SCOPES ? env.SHOPIFY_SCOPES.split(",").map((s) => s.trim()) : DEFAULT_SCOPES,
    backendUrl: (env.BACKEND_URL ?? "http://localhost:8080").replace(/\/$/, ""),
    backendSecret: env.MICROSTOCK_SHOPIFY_APP_SECRET ?? "local-shopify-app-secret",
  };
}
