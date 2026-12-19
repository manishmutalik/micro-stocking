/**
 * Order tracking from its signed link (design S5), in the brand's theme with its name and logo and
 * no network branding (STF-05, STF-06). Works without signing in.
 *
 * App: Storefront. Route: /t/[token].
 */
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { TrackingScreen } from "@/features/tracking/TrackingScreen";
import { loadTracking } from "@/features/tracking/actions";
import { brandThemeStyle } from "@/features/theme/brandTheme";
import { storefrontPage } from "@/lib/backend";

type Props = { readonly params: Promise<{ token: string }> };

export const dynamic = "force-dynamic";

/** Page title. */
export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const tracking = await loadTracking((await params).token);
  return tracking ? { title: `Your order · ${tracking.brandName}`, robots: { index: false } } : {};
}

/** The tracking page. */
export default async function TrackingPage({ params }: Props) {
  const { token } = await params;
  const tracking = await loadTracking(token);
  if (!tracking) notFound();
  const page = await storefrontPage(tracking.brandSlug);
  return (
    <div style={page ? brandThemeStyle(page.theme) : undefined} className="min-h-dvh bg-surface">
      <TrackingScreen token={token} initial={tracking} />
    </div>
  );
}
