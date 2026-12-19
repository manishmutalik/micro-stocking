/**
 * Checkout: phone OTP, address with map pin, delivery option and payment (designs S3, S4).
 *
 * App: Storefront. Route: /[brandSlug]/checkout. Rules: ORD-02, ORD-04, STF-02, STF-03.
 */
import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { CheckoutScreen } from "@/features/checkout/CheckoutScreen";
import { storefrontPage } from "@/lib/backend";

type Props = {
  readonly params: Promise<{ brandSlug: string }>;
  readonly searchParams: Promise<{ option?: string }>;
};

/** Page title. */
export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const page = await storefrontPage((await params).brandSlug);
  return page ? { title: `Checkout · ${page.displayName}` } : {};
}

/** The checkout page. */
export default async function CheckoutPage({ params, searchParams }: Props) {
  const page = await storefrontPage((await params).brandSlug);
  if (!page) notFound();
  const option = (await searchParams).option === "EXPRESS" ? "EXPRESS" : "SAME_DAY";
  return (
    <main className="mx-auto flex max-w-xl flex-col gap-gutter-lg px-card-pad pt-gutter-lg">
      <header className="flex items-center gap-gutter-md">
        <Link
          href={`/${page.slug}/cart`}
          aria-label="Back to cart"
          className="flex h-11 w-11 items-center justify-center rounded-full border border-outline bg-surface-container-lowest text-heading"
        >
          <span aria-hidden="true">←</span>
        </Link>
        <div className="flex flex-col">
          <h1 className="text-title">Checkout</h1>
          <p className="font-brand text-small text-on-surface-variant">{page.displayName}</p>
        </div>
      </header>
      <CheckoutScreen slug={page.slug} brandName={page.displayName} initialOption={option} />
    </main>
  );
}
