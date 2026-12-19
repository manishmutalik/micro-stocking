/**
 * Loads the signed-in brand for the stock pages, or sends the user where they belong.
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01 / IDN-03 (only the signed-in brand's data).
 */
import "server-only";
import { redirect } from "next/navigation";
import { backend, currentUser } from "@/lib/session";

/** The signed-in brand and a client for its calls; redirects if signed out or not yet verified. */
export async function signedInBrand() {
  const me = await currentUser();
  if (!me) redirect("/sign-in");
  if (!me.brandId) redirect("/sign-up");
  const api = await backend();
  const { data: brand } = await api.GET("/api/v1/brands/{id}", {
    params: { path: { id: me.brandId } },
    cache: "no-store",
  });
  if (!brand) redirect("/sign-in");
  if (brand.status !== "VERIFIED") redirect("/onboarding");
  return { api, brand };
}
