/**
 * Route `/sign-up`: the brand sign-up wizard (design B2). Needs a signed-in phone; a phone that
 * already has a brand goes to its status page.
 *
 * App: Brand portal.
 */
import { redirect } from "next/navigation";
import { SignUpWizard } from "@/features/onboarding/SignUpWizard";
import { currentUser, publicBackend } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The sign-up page. */
export default async function SignUpPage() {
  const me = await currentUser();
  if (!me) redirect("/sign-in");
  if (me.brandId) redirect("/onboarding");
  const api = publicBackend();
  const [plans, cities] = await Promise.all([
    api.GET("/api/v1/plans", { cache: "no-store" }),
    api.GET("/api/v1/cities", { cache: "no-store" }),
  ]);
  return (
    <main className="mx-auto flex max-w-4xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-xs">
        <p className="text-caption text-on-surface-variant">Brand onboarding</p>
        <h1 className="text-display">Set up your brand</h1>
      </header>
      <SignUpWizard
        plans={plans.data ?? []}
        cities={(cities.data ?? []).map((city) => ({ id: city.id, name: city.name }))}
      />
    </main>
  );
}
