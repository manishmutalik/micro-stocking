// Starts the Shopify app shell on port 3003 (PORT to change).
import { createShopifyAppShell } from "./server.ts";

const port = Number(process.env.PORT ?? 3003);
const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";
createShopifyAppShell(backendUrl).listen(port, () => console.log(`shopify-app shell listening on :${port}`));
