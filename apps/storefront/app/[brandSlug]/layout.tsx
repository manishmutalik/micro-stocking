/**
 * Every page of one brand's store: applies the brand's theme server-side (STF-06) and keeps the
 * cart for that brand only (ORD-01, STF-01). Unknown or unverified brands are "not found" (CAT-02).
 *
 * App: Storefront. Route: /[brandSlug]/*.
 */
import { notFound } from "next/navigation";
import type { ReactNode } from "react";
import { CartProvider } from "@/features/cart/CartProvider";
import { brandThemeStyle } from "@/features/theme/brandTheme";
import { storefrontPage } from "@/lib/backend";

/** Wraps the store's pages in its theme and cart. */
export default async function BrandLayout({
  children,
  params,
}: {
  readonly children: ReactNode;
  readonly params: Promise<{ brandSlug: string }>;
}) {
  const { brandSlug } = await params;
  const page = await storefrontPage(brandSlug);
  if (!page) notFound();
  return (
    <div style={brandThemeStyle(page.theme)} className="min-h-dvh bg-surface">
      <CartProvider slug={page.slug}>{children}</CartProvider>
    </div>
  );
}
