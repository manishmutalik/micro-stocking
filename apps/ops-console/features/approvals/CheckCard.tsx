/**
 * One document in the review panel (design O4): a large preview tile that opens the document,
 * its status, "Approve" (sage) and "Reject" (secondary, asks for a reason inline). Opening the
 * document is audited by the backend (IDN-04), so documents open only on purpose, never as
 * background thumbnails.
 *
 * Feature: approvals. App: Ops console. Rules: IDN-04, OPS-01.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { decideCheck, type DecisionState } from "./actions";
import type { ApplicantKind, ReviewCheck } from "./model";
import { CheckStatusBadge } from "./CheckStatusBadge";

/** Props for {@link CheckCard}. */
export interface CheckCardProps {
  readonly kind: ApplicantKind;
  readonly applicantId: string;
  readonly item: ReviewCheck;
  /** False once the application is decided; buttons are then hidden. */
  readonly reviewable: boolean;
}

/** A document tile with its approve and reject controls. */
export function CheckCard({ kind, applicantId, item, reviewable }: CheckCardProps) {
  const [state, action, pending] = useActionState<DecisionState, FormData>(decideCheck, {});
  const [rejecting, setRejecting] = useState(false);
  const hasDocument = item.status !== "MISSING";
  const href = `/documents/${kind}/${applicantId}/${item.check}`;
  return (
    <article className="flex flex-col gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-gutter-lg">
      {hasDocument ? (
        <a
          href={href}
          target="_blank"
          rel="noreferrer"
          className="flex aspect-[4/3] flex-col items-center justify-center gap-gutter-xs rounded-sm bg-surface-container-low text-small text-on-surface-variant hover:bg-surface-container"
        >
          <span aria-hidden className="text-title">
            ▤
          </span>
          <span className="max-w-full truncate px-gutter-sm">{item.fileName ?? "Document"}</span>
          <span className="font-semibold text-on-surface underline">Open document</span>
        </a>
      ) : (
        <div className="flex aspect-[4/3] items-center justify-center rounded-sm border border-dashed border-outline-variant text-small text-on-surface-variant">
          Not uploaded yet
        </div>
      )}
      <div className="flex items-start justify-between gap-gutter-sm">
        <h3 className="text-small font-semibold">{item.label}</h3>
        <CheckStatusBadge status={item.status} />
      </div>
      {item.reviewNote && item.status === "REJECTED" ? (
        <p className="text-caption text-on-surface-variant">Reason: {item.reviewNote}</p>
      ) : null}
      {reviewable && hasDocument ? (
        <form action={action} className="flex flex-col gap-gutter-sm">
          <input type="hidden" name="kind" value={kind} />
          <input type="hidden" name="id" value={applicantId} />
          <input type="hidden" name="check" value={item.check} />
          {rejecting ? (
            <>
              <label className="flex flex-col gap-gutter-xs text-caption">
                Why is it rejected? The applicant sees this.
                <input
                  name="reason"
                  required
                  autoFocus
                  className="h-11 rounded-sm border border-outline-variant px-gutter-md text-small"
                  placeholder="For example: photo is blurred, please upload again"
                />
              </label>
              <div className="flex gap-gutter-sm">
                <Button
                  type="submit"
                  name="decision"
                  value="REJECT"
                  variant="secondary"
                  disabled={pending}
                  className="flex-1"
                >
                  Reject
                </Button>
                <Button
                  type="button"
                  variant="secondary"
                  onClick={() => setRejecting(false)}
                  className="flex-1"
                >
                  Cancel
                </Button>
              </div>
            </>
          ) : (
            <div className="flex gap-gutter-sm">
              <input type="hidden" name="reason" value="Document checked and matches the application" />
              <button
                type="submit"
                name="decision"
                value="APPROVE"
                disabled={pending || item.status === "APPROVED"}
                className="h-11 flex-1 rounded-button bg-sage-tint text-small font-semibold text-on-sage disabled:opacity-50"
              >
                Approve
              </button>
              <button
                type="button"
                onClick={() => setRejecting(true)}
                className="h-11 flex-1 rounded-button border border-outline bg-surface-container-lowest text-small font-semibold"
              >
                Reject
              </button>
            </div>
          )}
          {state.error ? (
            <p role="alert" className="text-caption text-on-rose">
              {state.error}
            </p>
          ) : null}
        </form>
      ) : null}
    </article>
  );
}
