/**
 * Shopify app shell (Module 9, Shopify-facing part). Build step 1 only proves the app starts and
 * can see the backend. Install/OAuth, the in-Shopify settings screen and webhook handling (SHP-01)
 * are built in step 7 with Shopify's app framework; the listing method is an open decision.
 */
import { createServer, type Server } from "node:http";

/** Creates the shell server: `/health` and a status page. */
export function createShopifyAppShell(backendUrl: string): Server {
  return createServer(async (req, res) => {
    if (req.url === "/health") {
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ status: "UP" }));
      return;
    }
    const backend = await fetch(`${backendUrl}/api/v1/system/status`)
      .then((r) => (r.ok ? "connected" : `answered ${r.status}`))
      .catch(() => "not reachable");
    res.writeHead(200, { "content-type": "text/plain; charset=utf-8" });
    res.end(`Micro-Stocking Network Shopify app (shell)\nBackend: ${backend}\n`);
  });
}
