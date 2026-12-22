/**
 * The brand portal's top navigation (B3 layout): the brand, its plan and the features that are open
 * so far. More items (orders, storefront, team) join as their build steps land.
 *
 * Feature: shell. App: Brand portal. Rules: BRP-02 (only features for the brand's plan are shown).
 */
import Link from "next/link";
import { signOut } from "@/features/auth/actions";

/** Props for {@link BrandNav}. */
export interface BrandNavProps {
  readonly brandName: string;
  readonly plan: "FULFIL" | "STOREFRONT";
  /** Which item is open. */
  readonly current: "home" | "stock" | "shopify" | "billing";
  /** Stock opens once ops verify the brand (stock can only go to verified stockists for a live brand). */
  readonly verified: boolean;
}

/** The navigation bar. */
export function BrandNav({ brandName, plan, current, verified }: BrandNavProps) {
  const items = [
    { key: "home", href: "/onboarding", label: "Home" },
    ...(verified ? [{ key: "stock", href: "/stock", label: "Stock" }] : []),
    // BRP-02: Shopify is a Fulfil-plan feature; Storefront brands sell on their own storefront.
    ...(verified && plan === "FULFIL" ? [{ key: "shopify", href: "/shopify", label: "Shopify" }] : []),
    ...(verified ? [{ key: "billing", href: "/billing", label: "Billing" }] : []),
  ] as const;
  return (
    <nav className="flex flex-wrap items-center justify-between gap-gutter-md border-b border-outline pb-gutter-md">
      <div className="flex flex-col">
        <span className="text-small font-semibold">{brandName}</span>
        <span className="text-caption text-on-surface-variant">
          Pune · {plan === "STOREFRONT" ? "Storefront" : "Fulfil"}
        </span>
      </div>
      <ul className="flex items-center gap-gutter-sm">
        {items.map((item) => (
          <li key={item.key}>
            <Link
              href={item.href}
              aria-current={item.key === current ? "page" : undefined}
              className={`rounded-full px-gutter-md py-gutter-xs text-small ${
                item.key === current
                  ? "bg-primary-tint font-semibold text-on-primary"
                  : "text-on-surface-variant"
              }`}
            >
              {item.label}
            </Link>
          </li>
        ))}
        <li>
          <form action={signOut}>
            <button type="submit" className="px-gutter-sm text-small text-on-surface-variant underline">
              Sign out
            </button>
          </form>
        </li>
      </ul>
    </nav>
  );
}
