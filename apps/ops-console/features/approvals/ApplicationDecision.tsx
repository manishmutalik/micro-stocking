/**
 * The application-level controls: "Activate stockist" / "Verify brand" once every check is
 * approved (design O4), and "Reject application" with a reason at any time.
 *
 * Feature: approvals. App: Ops console. Rules: IDN-02, CAT-02, OPS-01.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { decideApplication, type DecisionState } from "./actions";
import type { ApplicantKind } from "./model";

/** Props for {@link ApplicationDecision}. */
export interface ApplicationDecisionProps {
  readonly kind: ApplicantKind;
  readonly applicantId: string;
  readonly canApprove: boolean;
}

/** Activate and reject buttons for the whole application. */
export function ApplicationDecision({ kind, applicantId, canApprove }: ApplicationDecisionProps) {
  const [state, action, pending] = useActionState<DecisionState, FormData>(decideApplication, {});
  const [rejecting, setRejecting] = useState(false);
  const approveLabel = kind === "stockists" ? "Activate stockist" : "Verify brand";
  const approveReason =
    kind === "stockists" ? "All five checks approved" : "GST, FSSAI and bank account checks approved";
  return (
    <div className="flex flex-col items-end gap-gutter-sm">
      {rejecting ? (
        <form action={action} className="flex flex-wrap items-end gap-gutter-sm">
          <input type="hidden" name="kind" value={kind} />
          <input type="hidden" name="id" value={applicantId} />
          <label className="flex flex-col gap-gutter-xs text-caption">
            Reason for rejecting the application
            <input
              name="reason"
              required
              autoFocus
              className="h-11 w-72 rounded-sm border border-outline-variant px-gutter-md text-small"
            />
          </label>
          <Button type="submit" name="decision" value="REJECT" variant="secondary" disabled={pending}>
            Reject application
          </Button>
          <Button type="button" variant="secondary" onClick={() => setRejecting(false)}>
            Cancel
          </Button>
        </form>
      ) : (
        <form action={action} className="flex gap-gutter-sm">
          <input type="hidden" name="kind" value={kind} />
          <input type="hidden" name="id" value={applicantId} />
          <input type="hidden" name="reason" value={approveReason} />
          <Button type="button" variant="secondary" onClick={() => setRejecting(true)}>
            Reject application
          </Button>
          {canApprove ? (
            <Button type="submit" name="decision" value="APPROVE" disabled={pending}>
              {approveLabel}
            </Button>
          ) : null}
        </form>
      )}
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
    </div>
  );
}
