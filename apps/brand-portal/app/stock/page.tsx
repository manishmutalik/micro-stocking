/**
 * Route `/stock` (B3 "Stock across Pune"): stock by product, area, stockist and batch, low-stock and
 * expiry alerts, deliveries on the way and return requests.
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01 (own brand only), BRP-03 (read from the ledger on
 * every visit, never cached), INV-07.
 */
import { Card, StatusBadge } from "@microstock/ui";
import Link from "next/link";
import { BrandNav } from "@/features/shell/BrandNav";
import { signedInBrand } from "@/features/stock/brand";
import { Deliveries } from "@/features/stock/Deliveries";
import { formatDate } from "@/features/stock/format";
import { StockTable } from "@/features/stock/StockTable";

export const dynamic = "force-dynamic";

/** The stock page. */
export default async function StockPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ area?: string; returned?: string }>;
}) {
  const { area, returned } = await searchParams;
  const { api, brand } = await signedInBrand();
  const path = { params: { path: { brandId: brand.id } }, cache: "no-store" as const };
  const [{ data: stock }, { data: notes }, { data: returns }] = await Promise.all([
    api.GET("/api/v1/brands/{brandId}/stock", path),
    api.GET("/api/v1/brands/{brandId}/inbound-notes", path),
    api.GET("/api/v1/brands/{brandId}/return-requests", path),
  ]);
  if (!stock) throw new Error("Stock could not be loaded. Please refresh.");
  const minutesAgo = Math.max(0, Math.round((Date.now() - new Date(stock.asOf).getTime()) / 60_000));
  return (
    <main className="mx-auto flex max-w-5xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <BrandNav brandName={brand.displayName} plan={brand.plan} current="stock" verified />
      <header className="flex flex-wrap items-end justify-between gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <h1 className="text-display">Stock across Pune</h1>
          <p className="text-small text-on-surface-variant">
            {stock.totalOnHand} total units across {stock.stockistCount} home stockists · Updated{" "}
            {minutesAgo === 0 ? "just now" : `${minutesAgo} min ago`}
          </p>
        </div>
        <Link
          href="/stock/send"
          className="flex h-13 items-center rounded-button bg-primary px-gutter-xl font-semibold text-on-primary"
        >
          + Send stock
        </Link>
      </header>
      {returned ? (
        <StatusBadge status="delivered" label="Return requested. Ops will arrange the pickup." />
      ) : null}
      <nav aria-label="Areas" className="flex flex-wrap gap-gutter-sm">
        {[{ id: undefined, name: "All" }, ...stock.areas].map((a) => (
          <Link
            key={a.id ?? "all"}
            href={a.id ? `/stock?area=${a.id}` : "/stock"}
            aria-current={(a.id ?? undefined) === area ? "page" : undefined}
            className={`rounded-full border px-gutter-md py-gutter-xs text-small ${
              (a.id ?? undefined) === area
                ? "border-primary bg-primary-tint text-on-primary"
                : "border-outline"
            }`}
          >
            {a.name}
          </Link>
        ))}
      </nav>
      <StockTable stock={stock} areaId={area} />
      <section className="grid gap-gutter-xl md:grid-cols-2">
        <Card className="flex flex-col gap-gutter-md">
          <h2 className="text-heading">Deliveries</h2>
          <Deliveries notes={notes ?? []} />
        </Card>
        <Card className="flex flex-col gap-gutter-md">
          <h2 className="text-heading">Return requests</h2>
          {(returns ?? []).length === 0 ? (
            <p className="text-small text-on-surface-variant">
              None. Open a product above and choose “Request return” on a batch.
            </p>
          ) : (
            <ul className="flex flex-col gap-gutter-sm">
              {(returns ?? []).map((r) => (
                <li key={r.id} className="flex items-center justify-between gap-gutter-sm text-small">
                  <span>
                    {r.units} × {r.skuName}
                    {r.stockistName ? ` from ${r.stockistName}` : ""} · {formatDate(r.createdAt)}
                  </span>
                  <StatusBadge
                    status={
                      r.status === "DONE" ? "delivered" : r.status === "CANCELLED" ? "failed" : "packing"
                    }
                    label={
                      r.status === "DONE" ? "Returned" : r.status === "CANCELLED" ? "Cancelled" : "Requested"
                    }
                  />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </section>
      {typeof stock.lowStockThreshold === "number" ? (
        <p className="text-caption text-on-surface-variant">
          “Low” means fewer than {stock.lowStockThreshold} sellable units in an area. Units with under{" "}
          {stock.minDaysAtDispatch} days to expiry are not sold.
        </p>
      ) : null}
    </main>
  );
}
