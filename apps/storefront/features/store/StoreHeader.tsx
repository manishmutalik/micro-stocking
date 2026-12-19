/**
 * The store's hero (designs S1 and S7): banner on the brand's accent colour, round logo, name in
 * the brand font, story and the sage "Same-day delivery in Pune" badge.
 *
 * Feature: store. App: Storefront.
 */
import type { StorefrontPage } from "@/lib/backend";
import { imageSrc } from "@/lib/images";

/** Hero band for one brand. */
export function StoreHeader({ page }: { readonly page: StorefrontPage }) {
  const banner = imageSrc(page.bannerUrl);
  const logo = imageSrc(page.logoUrl);
  return (
    <header className="flex flex-col">
      <div className="relative overflow-hidden bg-[var(--color-accent)] md:mx-desktop-pad md:mt-desktop-pad md:rounded-card">
        {banner ? (
          // eslint-disable-next-line @next/next/no-img-element -- the banner is the page's main image
          <img
            src={banner}
            alt=""
            width={1200}
            height={600}
            fetchPriority="high"
            className="aspect-[2/1] w-full object-cover md:aspect-[3/1]"
          />
        ) : (
          <div className="aspect-[3/1] w-full" />
        )}
        <div className="absolute inset-x-0 top-0 h-1 bg-primary" />
      </div>
      <div className="flex flex-col items-center gap-gutter-sm px-card-pad text-center md:px-desktop-pad">
        <div className="relative z-10 -mt-10 rounded-full border-4 border-surface bg-surface shadow-whisper">
          {logo ? (
            // eslint-disable-next-line @next/next/no-img-element -- small square logo
            <img
              src={logo}
              alt={`${page.displayName} logo`}
              width={80}
              height={80}
              className="h-20 w-20 rounded-full object-cover"
            />
          ) : (
            <span className="font-brand flex h-20 w-20 items-center justify-center rounded-full bg-primary text-display text-on-primary">
              {page.displayName.charAt(0)}
            </span>
          )}
        </div>
        <h1 className="font-brand text-display">{page.displayName}</h1>
        {page.story && <p className="max-w-xl text-body text-pretty text-on-surface-variant">{page.story}</p>}
        <span
          role="status"
          className="mt-gutter-xs inline-flex items-center gap-gutter-xs rounded-full bg-sage-tint px-gutter-md py-gutter-xs text-small text-on-sage"
        >
          <svg aria-hidden="true" viewBox="0 0 24 24" className="h-4 w-4 fill-current">
            <path d="M11 21h-1l1-7H7.5c-.88 0-.33-.75-.31-.78C8.48 10.94 10.42 7.54 13.01 3h1l-1 7h3.51c.4 0 .62.19.4.66C12.97 17.55 11 21 11 21z" />
          </svg>
          Same-day delivery in Pune
        </span>
      </div>
    </header>
  );
}
