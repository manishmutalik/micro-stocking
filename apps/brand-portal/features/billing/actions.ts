/**
 * Billing server action: the plan change request.
 *
 * Feature: billing. App: Brand portal. Rules: BRP-02, CAT-05, BRP-04 (plain-language errors).
 */
"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { backend, currentUser, errorMessage } from "@/lib/session";

/** State of the change-plan form. */
export interface ChangePlanState {
  readonly error?: string;
}

/** Asks for the Fulfil plan from the next billing month. */
export async function moveToFulfil(_: ChangePlanState): Promise<ChangePlanState> {
  const me = await currentUser();
  if (!me?.brandId) redirect("/sign-in");
  const api = await backend();
  const { data, error } = await api.POST("/api/v1/brands/{id}/plan-change", {
    params: { path: { id: me.brandId } },
    body: { plan: "FULFIL" },
  });
  if (!data) return { error: errorMessage(error) };
  revalidatePath("/billing");
  return {};
}
