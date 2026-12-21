/**
 * Message log and template actions. Sending a failed message again is logged; editing a template needs
 * an admin and a reason, which the backend writes to the audit log (OPS-01, OPS-02).
 *
 * Feature: messages. App: Ops console. Rules: NTF-01, NTF-02, OPS-01, OPS-02.
 */
"use server";

import { revalidatePath } from "next/cache";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

/** Result shown next to the form. */
export interface MessageActionState {
  readonly error?: string;
  readonly done?: boolean;
}

async function finish(result: unknown, path: string): Promise<MessageActionState> {
  // Error bodies are not in the OpenAPI spec, so the client types them as never.
  const { error, response } = result as { error?: unknown; response: Response };
  signInAgainIfUnauthorised(response);
  if (error || !response.ok) return { error: errorMessage(error) };
  revalidatePath(path);
  return { done: true };
}

/** Queues a failed message again. Form field: id. */
export async function retryMessage(_: MessageActionState, form: FormData): Promise<MessageActionState> {
  const api = await backend();
  return finish(
    await api.POST("/api/v1/notifications/{id}/retry", { params: { path: { id: String(form.get("id")) } } }),
    "/messages",
  );
}

/** Saves a template edit. Form fields: id, subject, body, smallPrint, active, reason. */
export async function saveTemplate(_: MessageActionState, form: FormData): Promise<MessageActionState> {
  const reason = String(form.get("reason") ?? "").trim();
  if (!reason) return { error: "Please say why you are changing this message." };
  const subject = String(form.get("subject") ?? "").trim();
  const smallPrint = String(form.get("smallPrint") ?? "").trim();
  const api = await backend();
  return finish(
    await api.PUT("/api/v1/notifications/templates/{id}", {
      params: { path: { id: String(form.get("id")) } },
      body: {
        body: String(form.get("body") ?? ""),
        subject: subject || undefined,
        smallPrint: smallPrint || undefined,
        active: form.get("active") === "on",
        reason,
      },
    }),
    "/messages/templates",
  );
}
