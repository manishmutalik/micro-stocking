/**
 * Product page for links shared to one product: photos, price, pack size, description and add to
 * cart. On the store page the same details open as a bottom sheet instead (design S2).
 *
 * App: Storefront. Route: /[brandSlug]/p/[sku]. Rules: STF-01, STF-03.
 */
import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { AddToCart } from "@/features/store/AddToCart";
import { CartBar } from "@/features/store/CartBar";
import { Price } from "@/features/store/Price";
import { StoreFooter } from "@/features/store/StoreFooter";
import { storefrontPage } from "@/lib/backend";
import { imageSrc } from "@/lib/images";

type Params = { readonly params: Promise<{ brandSlug: string; sku: string }> };

async function find(params: Params["params"]) {
  const { brandSlug, sku } = await params;
  const page = await storefrontPage(brandSlug);
  const product = page?.products.find((p) => p.id === sku);
  return page && product ? { page, product } : undefined;
}

/** Title for shared product links. */
export async function generateMetadata({ params }: Params): Promise<Metadata> {
  const found = await find(params);
  if (!found) return {};
  return {
    title: `${found.product.name} · ${found.page.displayName}`,
    description: found.product.description ?? undefined,
  };
}

/** The product page. */
export default async function ProductPage({ params }: Params) {
  const found = await find(params);
  if (!found) notFound();
  const { page, product } = found;
  const image = imageSrc(product.imageUrls[0]);
  return (
    <>
      <main className="mx-auto flex max-w-4xl flex-col gap-gutter-xl px-card-pad pt-gutter-lg pb-32 md:px-desktop-pad">
        <Link
          href={`/${page.slug}`}
          className="font-brand inline-flex items-center gap-gutter-sm text-heading"
        >
          <span aria-hidden="true">←</span> {page.displayName}
        </Link>
        <div className="grid gap-gutter-xl md:grid-cols-2">
          <div className="aspect-square overflow-hidden rounded-card border border-outline bg-surface-container-low">
            {image && (
              // eslint-disable-next-line @next/next/no-img-element -- pre-sized WebP from the catalogue
              <img
                src={image}
                alt={product.name}
                width={800}
                height={800}
                className="h-full w-full object-cover"
              />
            )}
          </div>
          <div className="flex flex-col gap-gutter-md">
            <h1 className="font-brand text-display">{product.name}</h1>
            <p className="text-body text-on-surface-variant">{product.packSize}</p>
            <Price price={product.sellingPricePaise} mrp={product.mrpPaise} large />
            {product.description && (
              <p className="text-body text-on-surface-variant">{product.description}</p>
            )}
            <p className="inline-flex self-start rounded-full bg-sage-tint px-gutter-md py-gutter-xs text-small text-on-sage">
              Same-day delivery in Pune
            </p>
            <div className="pt-gutter-md">
              <AddToCart skuId={product.id} name={product.name} pricePaise={product.sellingPricePaise} />
            </div>
          </div>
        </div>
        <StoreFooter />
      </main>
      <CartBar slug={page.slug} />
    </>
  );
}
