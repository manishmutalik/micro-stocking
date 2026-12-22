/**
 * Finance actions: run payouts, record a brand's payment, and change the billing switches. Each needs a
 * reason, which the backend writes to the audit log; payouts and switches need an admin.
 *
 * Feature: finance. App: Ops console. Rules: OPS-01, OPS-02, PAY-04, PAY-05, PAY-07.
 */
"use server";

import type { components } from "@microstock/api-client";
import { formatInr } from "@microstock/ui";
import { revalidatePath } from "next/cache";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

/** Result shown next to a form. */
export interface FinanceActionState {
  readonly error?: string;
  readonly done?: string;
}

type Run = components["schemas"]["PayoutRunView"];

function outcome(result: unknown, done: string): FinanceActionState {
  // Error bodies are not in the OpenAPI spec, so the client types them as never.
  const { error, response } = result as { error?: unknown; response: Response };
  signInAgainIfUnauthorised(response);
  if (error || !response.ok) return { error: errorMessage(error) };
  revalidatePath("/finance");
  return { done };
}

function runMessage(run?: Run): string {
  if (!run || run.sentCount + run.failedCount === 0) return "Nothing was due. No money was sent.";
  const failed = run.failedCount > 0 ? ` ${run.failedCount} failed; run again to retry.` : "";
  return `${run.sentCount} payout${run.sentCount === 1 ? "" : "s"} sent, ${formatInr(run.totalPaise)}.${failed}`;
}

/** Sends the payouts that are due. Form fields: cityId, kind, month (stockists only), reason. */
export async function runPayouts(_: FinanceActionState, form: FormData): Promise<FinanceActionState> {
  const kind = form.get("kind") === "STOCKISTS" ? "STOCKISTS" : "BRANDS";
  const api = await backend();
  const result = await api.POST("/api/v1/payouts/run", {
    body: {
      cityId: String(form.get("cityId")),
      kind,
      month: kind === "STOCKISTS" ? String(form.get("month")) : undefined,
      reason: String(form.get("reason") ?? ""),
    },
  });
  return outcome(result, runMessage(result.data));
}

/** Records that a brand paid its invoice. Form fields: statementId, reason. */
export async function invoiceReceived(_: FinanceActionState, form: FormData): Promise<FinanceActionState> {
  const api = await backend();
  return outcome(
    await api.POST("/api/v1/statements/{statementId}/received", {
      params: { path: { statementId: String(form.get("statementId")) } },
      body: { reason: String(form.get("reason") ?? "") },
    }),
    "Recorded.",
  );
}

/** Changes one switch or rate. Form fields: key, value (or percent), reason. */
export async function saveSwitch(_: FinanceActionState, form: FormData): Promise<FinanceActionState> {
  const typed = form.get("percent");
  let value: string | undefined;
  if (typed === null) {
    value = String(form.get("value"));
  } else if (String(typed).trim() !== "") {
    const percent = Number(typed);
    if (!Number.isFinite(percent) || percent < 0 || percent > 100) {
      return { error: "Write a rate between 0 and 100, like 18 or 0.5." };
    }
    value = String(Math.round(percent * 100));
  }
  const api = await backend();
  return outcome(
    await api.PUT("/api/v1/settings/{key}", {
      params: { path: { key: String(form.get("key")) } },
      body: { value, reason: String(form.get("reason") ?? "") },
    }),
    "Saved.",
  );
}
