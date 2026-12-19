/**
 * Route `/stock/return?sku=<id>&batch=<id>`: request a return of one batch (or of a product).
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01, INV-07.
 */
import { Card } from "@microstock/ui";
import Link from "next/link";
import { notFound } from "next/navigation";
import { BrandNav } from "@/features/shell/BrandNav";
import { signedInBrand } from "@/features/stock/brand";
import { formatDate } from "@/features/stock/format";
import { ReturnForm } from "@/features/stock/ReturnForm";

export const dynamic = "force-dynamic";

/** The return page. */
export default async function ReturnPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ sku?: string; batch?: string }>;
}) {
  const { sku: skuId, batch: batchId } = await searchParams;
  const { api, brand } = await signedInBrand();
  const { data: stock } = await api.GET("/api/v1/brands/{brandId}/stock", {
    params: { path: { brandId: brand.id } },
    cache: "no-store",
  });
  const sku = stock?.skus.find((s) => s.skuId === skuId);
  if (!sku) notFound();
  const batch = sku.batches.find((b) => b.batchId === batchId);
  return (
    <main className="mx-auto flex max-w-2xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <BrandNav brandName={brand.displayName} plan={brand.plan} current="stock" verified />
      <header className="flex flex-col gap-gutter-xs">
        <Link href="/stock" className="text-small text-on-surface-variant underline">
          ← Stock
        </Link>
        <h1 className="text-display">Request a return</h1>
        <p className="text-body">
          {sku.name} · {sku.packSize}
          {batch
            ? ` · batch ${batch.batchNumber} at ${batch.stockistName} (exp ${formatDate(batch.expiryDate)})`
            : ""}
        </p>
      </header>
      <Card>
        <ReturnForm
          skuId={sku.skuId}
          batchId={batch?.batchId}
          maxUnits={batch ? batch.onHand - batch.reserved : sku.onHand}
          suggestedReason={batch?.shortDated ? "Too close to expiry to sell" : ""}
        />
      </Card>
    </main>
  );
}
