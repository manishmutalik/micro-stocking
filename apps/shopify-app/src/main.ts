// Starts the Shopify app on port 3003 (PORT to change). Settings come from the environment: see README.md.
import { Backend } from "./backend.ts";
import { configFromEnv } from "./config.ts";
import { createShopifyApp } from "./server.ts";
import { shopifyGateway } from "./shopify.ts";

const config = configFromEnv();
const port = Number(process.env.PORT ?? 3003);
createShopifyApp({
  config,
  shopify: shopifyGateway(config),
  backend: new Backend(config.backendUrl, config.backendSecret),
}).listen(port, () => console.log(`shopify-app listening on :${port} (backend ${config.backendUrl})`));
