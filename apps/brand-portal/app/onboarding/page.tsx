/**
 * Route `/onboarding`: the brand's verification status (handover: onboarding → track verification).
 *
 * App: Brand portal. Rules: BRP-01 (only the signed-in brand's data).
 */
import { redirect } from "next/navigation";
import { ClearSignUpDraft } from "@/features/onboarding/ClearSignUpDraft";
import { OnboardingStatus } from "@/features/onboarding/OnboardingStatus";
import { BrandNav } from "@/features/shell/BrandNav";
import { backend, currentUser } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The status page. */
export default async function OnboardingPage() {
  const me = await currentUser();
  if (!me) redirect("/sign-in");
  if (!me.brandId) redirect("/sign-up");
  const api = await backend();
  const { data: brand } = await api.GET("/api/v1/brands/{id}", {
    params: { path: { id: me.brandId } },
    cache: "no-store",
  });
  if (!brand) redirect("/sign-in");
  return (
    <main className="mx-auto flex max-w-3xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <ClearSignUpDraft />
      <BrandNav
        brandName={brand.displayName}
        plan={brand.plan}
        current="home"
        verified={brand.status === "VERIFIED"}
      />
      <header className="flex flex-col gap-gutter-xs">
        <p className="text-caption text-on-surface-variant">Brand onboarding</p>
        <h1 className="text-display">{brand.displayName}</h1>
      </header>
      <OnboardingStatus brand={brand} storefrontUrl={process.env.STOREFRONT_URL ?? "http://localhost:3000"} />
    </main>
  );
}
