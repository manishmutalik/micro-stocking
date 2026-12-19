/**
 * Streams a catalogue image (product photo, logo, banner) from the backend. Image keys never
 * change once stored, so responses are cached for a long time. Module: apps/storefront.
 */
import { backendUrl } from "@/lib/backend";

/** `GET /img/{key}` → backend `GET /api/v1/catalogue/images/{key}`. */
export async function GET(_request: Request, { params }: { params: Promise<{ key: string[] }> }) {
  const { key } = await params;
  const path = key.map(encodeURIComponent).join("/");
  const upstream = await fetch(`${backendUrl}/api/v1/catalogue/images/${path}`, {
    next: { revalidate: 86400 },
  });
  if (!upstream.ok) return new Response("Not found", { status: 404 });
  return new Response(upstream.body, {
    headers: {
      "Content-Type": upstream.headers.get("Content-Type") ?? "application/octet-stream",
      "Cache-Control": "public, max-age=2592000, immutable",
    },
  });
}
