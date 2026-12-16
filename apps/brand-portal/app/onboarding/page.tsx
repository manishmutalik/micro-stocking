/**
 * Route `/onboarding`: the brand's verification status (handover: onboarding → track verification).
 *
 * App: Brand portal. Rules: BRP-01 (only the signed-in brand's data).
 */
import { redirect } from "next/navigation";
import { signOut } from "@/features/auth/actions";
import { ClearSignUpDraft } from "@/features/onboarding/ClearSignUpDraft";
import { OnboardingStatus } from "@/features/onboarding/OnboardingStatus";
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
      <header className="flex items-start justify-between gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <p className="text-caption text-on-surface-variant">Brand onboarding</p>
          <h1 className="text-display">{brand.displayName}</h1>
        </div>
        <form action={signOut}>
          <button type="submit" className="text-small text-on-surface-variant underline">
            Sign out
          </button>
        </form>
      </header>
      <OnboardingStatus brand={brand} storefrontUrl={process.env.STOREFRONT_URL ?? "http://localhost:3000"} />
    </main>
  );
}
