/**
 * Shows whether the backend answers and how much seed data it holds (1 city, 1 area,
 * 3 stockists, 3 brands, 20 SKUs). Server component: the fetch runs on the server.
 *
 * Feature: system-status. App: Brand portal.
 */
import { createApiClient } from "@microstock/api-client";
import { StatusBadge } from "@microstock/ui";

const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";

const labels: Record<string, string> = {
  cities: "Cities",
  areas: "Areas",
  stockists: "Stockists",
  brands: "Brands",
  skus: "SKUs",
};

/** Fetches `GET /api/v1/system/status` and lists the seed counts. */
export async function BackendStatus() {
  const api = createApiClient({ baseUrl: backendUrl });
  const result = await api.GET("/api/v1/system/status", { cache: "no-store" }).catch(() => undefined);
  const status = result?.data;
  if (!status) {
    return (
      <div className="flex flex-col gap-gutter-sm">
        <StatusBadge status="failed" label="Backend not reachable" />
        <p className="text-small text-on-surface-variant">
          Start local services with <code>docker compose up</code> (backend at {backendUrl}).
        </p>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-gutter-md">
      <StatusBadge status="delivered" label="Backend connected" />
      <dl className="grid grid-cols-2 gap-gutter-sm text-small">
        {Object.entries(status.data ?? {}).map(([table, count]) => (
          <div key={table} className="contents">
            <dt className="text-on-surface-variant">{labels[table] ?? table}</dt>
            <dd className="tabular-nums">{count}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
