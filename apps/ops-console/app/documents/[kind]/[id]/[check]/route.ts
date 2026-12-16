/**
 * Opens a verification document for ops: fetches it from the backend with the staff token (kept in
 * an httpOnly cookie) and streams it back. The backend writes every view to the audit log (IDN-04).
 *
 * App: Ops console.
 */
import { backendUrl, staffToken } from "@/lib/session";

const paths = { stockists: "stockists", brands: "brands" } as const;

/** `GET /documents/{stockists|brands}/{id}/{check}`. */
export async function GET(
  _request: Request,
  { params }: { params: Promise<{ kind: string; id: string; check: string }> },
): Promise<Response> {
  const { kind, id, check } = await params;
  const token = await staffToken();
  if (!token) return new Response("Please sign in.", { status: 401 });
  const segment = paths[kind as keyof typeof paths];
  if (!segment || !/^[0-9a-f-]{36}$/i.test(id) || !/^[A-Z_]+$/.test(check)) {
    return new Response("Not found.", { status: 404 });
  }
  const upstream = await fetch(`${backendUrl}/api/v1/${segment}/${id}/documents/${check}`, {
    headers: { Authorization: `Bearer ${token}` },
    cache: "no-store",
  });
  if (!upstream.ok) return new Response("This document could not be opened.", { status: upstream.status });
  return new Response(upstream.body, {
    headers: {
      "Content-Type": upstream.headers.get("Content-Type") ?? "application/octet-stream",
      "Content-Disposition": upstream.headers.get("Content-Disposition") ?? "inline",
      "Cache-Control": "no-store",
    },
  });
}
