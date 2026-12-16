/**
 * Approval decisions as server actions. Every decision carries a reason and is written to the
 * audit log by the backend (OPS-01). Activation succeeds only when every check is approved
 * (IDN-02, CAT-02); the backend enforces that, this screen only hides the button until then.
 *
 * Feature: approvals. App: Ops console.
 */
"use server";

import type { components } from "@microstock/api-client";
import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";
import type { ApplicantKind } from "./model";

/** Result shown next to the button that was pressed. */
export interface DecisionState {
  readonly error?: string;
}

type Decision = "APPROVE" | "REJECT";
type StockistCheck = components["schemas"]["VerificationBody"]["check"];
type BrandCheck = components["schemas"]["BrandVerificationBody"]["check"];

async function send(
  kind: ApplicantKind,
  id: string,
  check: string | null,
  decision: Decision,
  reason: string,
): Promise<DecisionState> {
  if (!reason.trim()) return { error: "Please give a reason." };
  const api = await backend();
  const result =
    kind === "stockists"
      ? await api.PATCH("/api/v1/stockists/{id}/verification", {
          params: { path: { id } },
          body: { check: check as StockistCheck, decision, reason: reason.trim() },
        })
      : await api.PATCH("/api/v1/brands/{id}/verification", {
          params: { path: { id } },
          body: { check: check as BrandCheck, decision, reason: reason.trim() },
        });
  // Error bodies are not in the OpenAPI spec, so the client types them as never.
  const { error, response } = result as { error?: unknown; response: Response };
  signInAgainIfUnauthorised(response);
  if (error) return { error: errorMessage(error) };
  revalidatePath("/approvals");
  // Keep the application selected, even once a decision has taken it out of the queue.
  redirect(`/approvals?tab=${kind}&id=${id}`);
}

/** Approves or rejects one document check. Form fields: kind, id, check, decision, reason. */
export async function decideCheck(_: DecisionState, form: FormData): Promise<DecisionState> {
  return send(
    form.get("kind") as ApplicantKind,
    String(form.get("id")),
    String(form.get("check")),
    form.get("decision") === "REJECT" ? "REJECT" : "APPROVE",
    String(form.get("reason") ?? ""),
  );
}

/** Activates (approves) or rejects the whole application. Form fields: kind, id, decision, reason. */
export async function decideApplication(_: DecisionState, form: FormData): Promise<DecisionState> {
  return send(
    form.get("kind") as ApplicantKind,
    String(form.get("id")),
    null,
    form.get("decision") === "REJECT" ? "REJECT" : "APPROVE",
    String(form.get("reason") ?? ""),
  );
}
