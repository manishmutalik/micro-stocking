/**
 * Upload or replace one document from the status page (after a rejection, or if an upload during
 * sign-up failed).
 *
 * Feature: onboarding. App: Brand portal.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { uploadDocument, type SignUpResult } from "./actions";
import { documentAccept } from "./schema";

/** A file picker and upload button for one check. */
export function DocumentUpload({ brandId, check, label }: { brandId: string; check: string; label: string }) {
  const [state, action, pending] = useActionState<SignUpResult, FormData>(uploadDocument, {});
  return (
    <form action={action} className="flex flex-wrap items-center gap-gutter-sm">
      <input type="hidden" name="brandId" value={brandId} />
      <input type="hidden" name="check" value={check} />
      <input
        type="file"
        name="file"
        accept={documentAccept}
        required
        aria-label={`New ${label}`}
        className="text-small"
      />
      <Button type="submit" variant="secondary" disabled={pending} className="h-11 text-small">
        {pending ? "Uploading…" : "Upload"}
      </Button>
      {state.error ? (
        <p role="alert" className="w-full text-caption text-on-rose">
          {state.error}
        </p>
      ) : null}
    </form>
  );
}
