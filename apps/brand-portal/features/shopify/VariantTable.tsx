/**
 * Matching the store's variants to the brand's products (SHP-02). Variants matched by barcode or SKU
 * code are matched on install; the brand fixes the rest here. Unmatched variants are never imported
 * or given stock.
 *
 * Feature: shopify. App: Brand portal. Rules: SHP-02.
 */
import { Button, formatInr } from "@microstock/ui";
import { mapVariant } from "./actions";

/** One store variant as the backend sends it. */
export interface VariantRow {
  readonly variantGid: string;
  readonly productTitle: string;
  readonly variantTitle?: string | null;
  readonly sku?: string | null;
  readonly barcode?: string | null;
  readonly pricePaise?: number | null;
  readonly skuId?: string | null;
  readonly matchedBy?: string | null;
}

/** Props for {@link VariantTable}. */
export interface VariantTableProps {
  readonly variants: readonly VariantRow[];
  readonly skus: readonly { readonly id: string; readonly label: string }[];
}

const matchedWords: Record<string, string> = {
  BARCODE: "Matched by barcode",
  SKU_CODE: "Matched by SKU code",
  BRAND: "Matched by you",
};

/** The table, one small form per row. */
export function VariantTable({ variants, skus }: VariantTableProps) {
  if (variants.length === 0) {
    return <p className="text-small text-on-surface-variant">No products read from Shopify yet.</p>;
  }
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-small">
        <thead className="text-caption text-on-surface-variant">
          <tr>
            <th className="py-gutter-xs pr-gutter-md font-normal">On Shopify</th>
            <th className="py-gutter-xs pr-gutter-md font-normal">Barcode / SKU</th>
            <th className="py-gutter-xs pr-gutter-md font-normal">Our product</th>
          </tr>
        </thead>
        <tbody>
          {variants.map((v) => (
            <tr key={v.variantGid} className="border-t border-outline-variant align-top">
              <td className="py-gutter-sm pr-gutter-md">
                <div className="font-semibold">{v.productTitle}</div>
                <div className="text-caption text-on-surface-variant">
                  {[v.variantTitle, typeof v.pricePaise === "number" ? formatInr(v.pricePaise) : null]
                    .filter(Boolean)
                    .join(" · ")}
                </div>
              </td>
              <td className="py-gutter-sm pr-gutter-md text-caption">
                <div>{v.barcode || "No barcode"}</div>
                <div className="text-on-surface-variant">{v.sku || "No SKU code"}</div>
              </td>
              <td className="py-gutter-sm">
                <form action={mapVariant} className="flex flex-wrap items-center gap-gutter-sm">
                  <input type="hidden" name="variantGid" value={v.variantGid} />
                  <select
                    name="skuId"
                    defaultValue={v.skuId ?? ""}
                    aria-label={`Our product for ${v.productTitle}`}
                    className="h-11 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-sm"
                  >
                    <option value="">Not ours (don&apos;t deliver)</option>
                    {skus.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.label}
                      </option>
                    ))}
                  </select>
                  <Button type="submit" variant="secondary">
                    Save
                  </Button>
                </form>
                <div className="pt-gutter-xs text-caption text-on-surface-variant">
                  {v.skuId ? (matchedWords[v.matchedBy ?? ""] ?? "Matched") : "Not matched"}
                </div>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
