/**
 * The only place the network appears on a Storefront: tiny muted footer text (design voice rule).
 * Feature: store. App: Storefront.
 */

/** "Delivered by ..." footer. */
export function StoreFooter() {
  return (
    <footer className="px-card-pad pt-gutter-xl text-center">
      <p className="text-caption text-on-surface-variant">
        Delivered same day by Micro-Stocking Network · Pune
      </p>
    </footer>
  );
}
