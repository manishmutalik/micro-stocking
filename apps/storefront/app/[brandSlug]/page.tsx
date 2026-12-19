/**
 * The brand's store page (design S1, themed as S7): logo, banner, story, "same-day delivery in
 * Pune" badge and the product grid. The brand is the hero; the network only appears in the footer.
 *
 * App: Storefront. Route: /[brandSlug]. Rules: STF-01, STF-04, STF-06, CAT-03.
 */
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { CartBar } from "@/features/store/CartBar";
import { ProductGrid } from "@/features/store/ProductGrid";
import { StoreHeader } from "@/features/store/StoreHeader";
import { StoreFooter } from "@/features/store/StoreFooter";
import { storefrontPage } from "@/lib/backend";

type Params = { readonly params: Promise<{ brandSlug: string }> };

/** Title and share preview for links posted on Instagram and WhatsApp. */
export async function generateMetadata({ params }: Params): Promise<Metadata> {
  const page = await storefrontPage((await params).brandSlug);
  if (!page) return {};
  return {
    title: `${page.displayName} · Same-day delivery in Pune`,
    description: page.story ?? undefined,
    openGraph: { title: page.displayName, description: page.story ?? undefined },
  };
}

/** The store page. */
export default async function StorePage({ params }: Params) {
  const page = await storefrontPage((await params).brandSlug);
  if (!page) notFound();
  return (
    <>
      <main className="mx-auto flex max-w-4xl flex-col gap-gutter-xl pb-32">
        <StoreHeader page={page} />
        <section aria-label="Products" className="flex flex-col gap-gutter-md px-card-pad md:px-desktop-pad">
          <div className="flex items-baseline justify-between">
            <h2 className="font-brand text-title">Shop</h2>
            <p className="text-small text-on-surface-variant tabular-nums">{page.products.length} products</p>
          </div>
          <ProductGrid products={page.products} />
        </section>
        <StoreFooter />
      </main>
      <CartBar slug={page.slug} />
    </>
  );
}
