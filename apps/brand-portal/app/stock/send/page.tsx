/**
 * Route `/stock/send`: plan stock for the city's verified stockists (handover `stock`: "plan inbound
 * stock per stockist, system suggests a split").
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01, INV-02, IDN-02.
 */
import Link from "next/link";
import { BrandNav } from "@/features/shell/BrandNav";
import { signedInBrand } from "@/features/stock/brand";
import { SendStockForm } from "@/features/stock/SendStockForm";

export const dynamic = "force-dynamic";

/** The send-stock page. */
export default async function SendStockPage() {
  const { api, brand } = await signedInBrand();
  const path = { params: { path: { brandId: brand.id } }, cache: "no-store" as const };
  const [{ data: skus }, { data: stock }] = await Promise.all([
    api.GET("/api/v1/brands/{brandId}/skus", path),
    api.GET("/api/v1/brands/{brandId}/stock", path),
  ]);
  const active = (skus ?? []).filter((s) => s.status === "ACTIVE");
  return (
    <main className="mx-auto flex max-w-3xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <BrandNav brandName={brand.displayName} plan={brand.plan} current="stock" verified />
      <header className="flex flex-col gap-gutter-xs">
        <Link href="/stock" className="text-small text-on-surface-variant underline">
          ← Stock
        </Link>
        <h1 className="text-display">Send stock</h1>
        <p className="text-body text-on-surface-variant">
          Pack each carton with one product and one batch. We print a QR label per carton; the stockist scans
          it when it arrives.
        </p>
      </header>
      {active.length === 0 ? (
        <p className="text-body">Add an active product to your catalogue first.</p>
      ) : (
        <SendStockForm
          skus={active.map((s) => ({ id: s.id, name: s.name, packSize: s.packSize }))}
          minExpiry={stock?.minExpiryToReceive ?? ""}
          minMonths={stock?.minMonthsAtInbound ?? 0}
        />
      )}
    </main>
  );
}
