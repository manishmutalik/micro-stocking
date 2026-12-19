/**
 * Stock by product (B3): total units, sellable units and a status pill per product; open a row to see
 * every batch by area and stockist with its expiry. Figures come straight from the inventory ledger
 * (BRP-03); the page reads them on every visit.
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01, BRP-03, INV-06, INV-07.
 */
import type { components } from "@microstock/api-client";
import { formatInr, StatusBadge } from "@microstock/ui";
import Link from "next/link";
import { formatDate } from "./format";

type Stock = components["schemas"]["BrandStockView"];
type Sku = components["schemas"]["SkuStockView"];

/** Props for {@link StockTable}. */
export interface StockTableProps {
  readonly stock: Stock;
  /** Show only batches in this area (from the area chips), or every area. */
  readonly areaId?: string;
}

/** The product list with expandable batch rows. */
export function StockTable({ stock, areaId }: StockTableProps) {
  const skus = stock.skus.filter((s) => s.onHand > 0 || s.lowInAreas.length > 0 || !areaId);
  if (skus.length === 0) {
    return (
      <p className="text-body text-on-surface-variant">
        No stock yet. Use “Send stock” to plan your first delivery.
      </p>
    );
  }
  return (
    <div className="flex flex-col divide-y divide-outline overflow-hidden rounded-card border border-outline bg-surface-container-lowest">
      <div className="hidden grid-cols-[1fr_7rem_7rem_12rem] gap-gutter-md px-gutter-lg py-gutter-sm text-caption text-on-surface-variant md:grid">
        <span>Product</span>
        <span>Total units</span>
        <span>Sellable</span>
        <span>Status</span>
      </div>
      {skus.map((sku) => (
        <SkuRow key={sku.skuId} sku={sku} areaId={areaId} minDays={stock.minDaysAtDispatch} />
      ))}
    </div>
  );
}

function SkuRow({
  sku,
  areaId,
  minDays,
}: {
  readonly sku: Sku;
  readonly areaId?: string;
  readonly minDays: number;
}) {
  const batches = areaId ? sku.batches.filter((b) => b.areaId === areaId) : sku.batches;
  const units = batches.reduce((sum, b) => sum + b.onHand, 0);
  return (
    <details className="group">
      <summary className="grid cursor-pointer list-none grid-cols-2 items-center gap-gutter-md px-gutter-lg py-gutter-md md:grid-cols-[1fr_7rem_7rem_12rem]">
        <span className="flex flex-col">
          <span className="text-small font-semibold">{sku.name}</span>
          <span className="text-caption text-on-surface-variant">
            {sku.packSize} · {formatInr(sku.sellingPricePaise)}
          </span>
        </span>
        <span className="text-body">{units}</span>
        <span className="text-small text-on-surface-variant">{sku.sellable} sellable</span>
        <span className="flex flex-wrap gap-gutter-xs">
          <SkuBadges sku={sku} />
        </span>
      </summary>
      <div className="flex flex-col gap-gutter-xs bg-surface px-gutter-lg py-gutter-md">
        {batches.length === 0 ? (
          <p className="text-small text-on-surface-variant">No stock in this area.</p>
        ) : (
          batches.map((b) => (
            <div
              key={b.batchId}
              className="grid grid-cols-2 items-center gap-gutter-sm text-small md:grid-cols-[1fr_8rem_9rem_6rem_7rem]"
            >
              <span>
                {b.areaName ?? "—"} · {b.stockistName}
              </span>
              <span className="text-caption text-on-surface-variant">Batch {b.batchNumber}</span>
              {b.shortDated ? (
                <StatusBadge status="near_expiry" label={`Exp ${formatDate(b.expiryDate)}`} />
              ) : (
                <span className="text-caption text-on-surface-variant">Exp {formatDate(b.expiryDate)}</span>
              )}
              <span>{b.onHand} units</span>
              <Link
                href={`/stock/return?sku=${sku.skuId}&batch=${b.batchId}`}
                className="text-caption text-on-surface-variant underline"
              >
                Request return
              </Link>
            </div>
          ))
        )}
        {sku.shortDatedUnits > 0 ? (
          <p className="text-caption text-on-peach">
            {sku.shortDatedUnits} units have under {minDays} days left, so they won’t be sent to customers.
            Ask for them back.
          </p>
        ) : null}
      </div>
    </details>
  );
}

function SkuBadges({ sku }: { readonly sku: Sku }) {
  const badges = [
    ...sku.lowInAreas.map((area) => (
      <StatusBadge key={`low-${area}`} status="low_stock" label={`Low in ${area}`} />
    )),
    ...(sku.shortDatedUnits > 0 ? [<StatusBadge key="exp" status="near_expiry" label="Expiring" />] : []),
  ];
  if (badges.length > 0) return <>{badges}</>;
  return sku.onHand > 0 ? (
    <StatusBadge status="delivered" label="Healthy" />
  ) : (
    <StatusBadge status="issue" label="Out of stock" />
  );
}
