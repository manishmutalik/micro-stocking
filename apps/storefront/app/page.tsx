/**
 * The Storefront's root address. Customers arrive on a brand's own link (`/[brandSlug]`) from
 * Instagram or WhatsApp; this page only lists the demo stores so the hosted demo has a front door.
 * STF-01: no search or recommendations across brands, just links.
 *
 * App: Storefront. Route: /.
 */
import Link from "next/link";
import { storefrontPage } from "@/lib/backend";
import { imageSrc } from "@/lib/images";

// Comma-separated store addresses to list, e.g. "saffron-hearth,monsoon-mill".
const DEMO_STORES = (process.env.STOREFRONT_DEMO_STORES ?? "saffron-hearth,monsoon-mill")
  .split(",")
  .map((s) => s.trim());

/** The demo front door. */
export default async function HomePage() {
  const pages = (
    await Promise.all(DEMO_STORES.map((slug) => storefrontPage(slug).catch(() => undefined)))
  ).filter((p) => p !== undefined);
  return (
    <main className="mx-auto flex min-h-dvh max-w-xl flex-col gap-gutter-xl px-card-pad py-section">
      <header className="flex flex-col gap-gutter-sm">
        <p className="text-caption text-on-surface-variant">Micro-Stocking Network · Pune</p>
        <h1 className="text-display">Brand stores</h1>
        <p className="text-body text-on-surface-variant">
          Each brand shares its own store link on Instagram and WhatsApp. Orders reach customers the same day
          from a stockist in their neighbourhood.
        </p>
      </header>
      <ul className="flex flex-col gap-gutter-md">
        {pages.map((page) => (
          <li key={page.slug}>
            <Link
              href={`/${page.slug}`}
              className="flex items-center gap-gutter-lg rounded-card border border-outline bg-surface-container-lowest p-gutter-lg transition-shadow hover:shadow-whisper"
            >
              {imageSrc(page.logoUrl) && (
                // eslint-disable-next-line @next/next/no-img-element -- small logo
                <img
                  src={imageSrc(page.logoUrl)}
                  alt=""
                  width={56}
                  height={56}
                  className="h-14 w-14 rounded-full"
                />
              )}
              <div className="flex min-w-0 flex-1 flex-col">
                <span className="text-heading">{page.displayName}</span>
                <span className="truncate text-small text-on-surface-variant">
                  {page.products.length} products · /{page.slug}
                </span>
              </div>
              <span aria-hidden="true" className="text-heading text-on-surface-variant">
                →
              </span>
            </Link>
          </li>
        ))}
        {pages.length === 0 && (
          <li className="rounded-card border border-outline bg-surface-container-lowest p-card-pad text-body text-on-surface-variant">
            The stores are waking up. Please refresh in a minute.
          </li>
        )}
      </ul>
    </main>
  );
}
