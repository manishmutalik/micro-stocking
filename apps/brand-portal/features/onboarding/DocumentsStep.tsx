/**
 * Step 2 of sign-up: the three documents ops check before the brand goes live (CAT-02). Files stay
 * in the browser until the final submit.
 *
 * Feature: onboarding. App: Brand portal. Rules: CAT-02.
 */
"use client";

import { Button, Card } from "@microstock/ui";
import { useState } from "react";
import { brandDocuments, documentAccept, maxDocumentBytes, type BrandDocumentCheck } from "./schema";

/** Props for {@link DocumentsStep}. */
export interface DocumentsStepProps {
  readonly files: Partial<Record<BrandDocumentCheck, File>>;
  readonly onChange: (files: Partial<Record<BrandDocumentCheck, File>>) => void;
  readonly onBack: () => void;
  readonly onContinue: () => void;
}

/** One file picker per document. */
export function DocumentsStep({ files, onChange, onBack, onContinue }: DocumentsStepProps) {
  const [error, setError] = useState<string>();
  const missing = brandDocuments.filter((d) => !files[d.check]);

  function pick(check: BrandDocumentCheck, file: File | undefined) {
    setError(undefined);
    if (file && file.size > maxDocumentBytes) {
      setError("Each document must be under 10 MB. Try a photo instead of a scan.");
      return;
    }
    onChange({ ...files, [check]: file });
  }

  return (
    <div className="flex flex-col gap-gutter-xl">
      <Card className="flex flex-col gap-gutter-lg">
        <p className="text-small text-on-surface-variant">
          A clear photo or PDF of each. Our team checks them, usually before your store can go live.
        </p>
        {brandDocuments.map((document) => (
          <label
            key={document.check}
            className="flex flex-wrap items-center justify-between gap-gutter-md rounded-sm border border-outline p-gutter-lg"
          >
            <span className="flex flex-col">
              <span className="text-body font-semibold">{document.label}</span>
              <span className="text-caption text-on-surface-variant">
                {files[document.check]?.name ?? "Photo (JPG, PNG) or PDF"}
              </span>
            </span>
            <input
              type="file"
              accept={documentAccept}
              aria-label={document.label}
              onChange={(event) => pick(document.check, event.target.files?.[0])}
              className="text-small"
            />
          </label>
        ))}
        {error ? (
          <p role="alert" className="text-small text-on-rose">
            {error}
          </p>
        ) : null}
      </Card>
      <div className="flex justify-between gap-gutter-md">
        <Button variant="secondary" onClick={onBack}>
          Back to business details
        </Button>
        <Button onClick={onContinue} disabled={missing.length > 0}>
          {missing.length > 0
            ? `${missing.length} document${missing.length === 1 ? "" : "s"} to add`
            : "Continue to plan"}
        </Button>
      </div>
    </div>
  );
}
