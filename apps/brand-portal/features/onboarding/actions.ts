/**
 * Brand sign-up and document uploads as server actions.
 *
 * Sign-up creates the brand with its plan (`POST /api/v1/brands`), refreshes the token so it carries
 * the new brand (ADR 0013), then uploads the three documents. The brand stays `PENDING` until ops
 * approve all three checks (CAT-02).
 *
 * Feature: onboarding. App: Brand portal. Rules: CAT-02, IDN-04.
 */
"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { backend, backendUrl, brandToken, errorField, errorMessage, saveBrandToken } from "@/lib/session";
import { brandDocuments, businessDetailsSchema, type BrandDocumentCheck } from "./schema";

/** What the wizard shows after a failed submit. */
export interface SignUpResult {
  readonly error?: string;
  /** Field the error belongs to, so the wizard can go back to it. */
  readonly field?: string;
}

/**
 * Submits the whole wizard. Form fields: the business details, `plan`, and one file per check
 * named after the check (e.g. `GST_REGISTRATION`).
 */
export async function submitSignUp(form: FormData): Promise<SignUpResult> {
  const parsed = businessDetailsSchema.safeParse(Object.fromEntries(form));
  if (!parsed.success) {
    const issue = parsed.error.issues[0];
    return { error: issue?.message, field: String(issue?.path[0] ?? "") };
  }
  const plan = form.get("plan") === "FULFIL" ? "FULFIL" : "STOREFRONT";
  const details = parsed.data;
  const api = await backend();
  const created = await api.POST("/api/v1/brands", {
    body: {
      ...details,
      slug: details.slug || null,
      contactEmail: details.contactEmail || null,
      plan,
    },
  });
  const createError = (created as { error?: unknown }).error;
  if (!created.data) return { error: errorMessage(createError), field: errorField(createError) };

  // The old token has no brand in it; the new one lets this user reach the brand they just made.
  const refreshed = await api.POST("/api/v1/auth/refresh");
  if (refreshed.data) await saveBrandToken(refreshed.data.token, refreshed.data.expiresAt);
  const token = refreshed.data?.token ?? (await brandToken());

  // A failed upload is not fatal: the status page lists missing documents with an upload button.
  for (const { check } of brandDocuments) {
    const file = form.get(check);
    if (file instanceof File && file.size > 0) await upload(created.data.id, check, file, token);
  }
  redirect("/onboarding");
}

/** Uploads or replaces one document from the status page. Form fields: brandId, check, file. */
export async function uploadDocument(_: SignUpResult, form: FormData): Promise<SignUpResult> {
  const file = form.get("file");
  if (!(file instanceof File) || file.size === 0) return { error: "Choose a photo or PDF of the document." };
  const check = String(form.get("check")) as BrandDocumentCheck;
  const error = await upload(String(form.get("brandId")), check, file, await brandToken());
  if (error) return { error };
  revalidatePath("/onboarding");
  return {};
}

// Multipart upload straight to the backend; returns the error message, if any.
async function upload(
  brandId: string,
  check: BrandDocumentCheck,
  file: File,
  token: string | undefined,
): Promise<string | undefined> {
  const body = new FormData();
  body.set("file", file, file.name);
  const response = await fetch(`${backendUrl}/api/v1/brands/${brandId}/documents/${check}`, {
    method: "PUT",
    headers: { Authorization: `Bearer ${token ?? ""}` },
    body,
  });
  if (response.ok) return undefined;
  return errorMessage(await response.json().catch(() => undefined), "The document could not be uploaded.");
}
