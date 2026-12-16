// The shell starts and answers its health check.
import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { test } from "node:test";
import { createShopifyAppShell } from "../src/server.ts";

test("answers /health", async () => {
  const server = createShopifyAppShell("http://127.0.0.1:1");
  await new Promise<void>((r) => server.listen(0, r));
  const res = await fetch(`http://127.0.0.1:${(server.address() as AddressInfo).port}/health`);
  assert.deepEqual(await res.json(), { status: "UP" });
  server.close();
});
