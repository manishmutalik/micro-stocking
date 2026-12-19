/**
 * The cart page: lines, delivery option and the backend's summary (design S3).
 *
 * App: Storefront. Route: /[brandSlug]/cart. Rules: ORD-01, ORD-03, ORD-04, STF-03.
 */
import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { CartScreen } from "@/features/cart/CartScreen";
import { storefrontPage } from "@/lib/backend";

type Params = { readonly params: Promise<{ brandSlug: string }> };

/** Page title. */
export async function generateMetadata({ params }: Params): Promise<Metadata> {
  const page = await storefrontPage((await params).brandSlug);
  return page ? { title: `Your cart · ${page.displayName}` } : {};
}

/** The cart page. */
export default async function CartPage({ params }: Params) {
  const page = await storefrontPage((await params).brandSlug);
  if (!page) notFound();
  return (
    <main className="mx-auto flex max-w-xl flex-col gap-gutter-lg px-card-pad pt-gutter-lg">
      <header className="flex items-center gap-gutter-md">
        <Link
          href={`/${page.slug}`}
          aria-label={`Back to ${page.displayName}`}
          className="flex h-11 w-11 items-center justify-center rounded-full border border-outline bg-surface-container-lowest text-heading"
        >
          <span aria-hidden="true">←</span>
        </Link>
        <div className="flex flex-col">
          <h1 className="text-title">Your cart</h1>
          <p className="font-brand text-small text-on-surface-variant">{page.displayName}</p>
        </div>
      </header>
      <CartScreen slug={page.slug} products={page.products} checkoutHref={`/${page.slug}/checkout`} />
    </main>
  );
}
