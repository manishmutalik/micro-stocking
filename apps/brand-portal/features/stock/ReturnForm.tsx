/**
 * Asks for stock to be sent back (handover `stock`: "request returns"), for example short-dated
 * batches the network won't sell (INV-07).
 *
 * Feature: stock. App: Brand portal. Rules: BRP-04.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { requestReturn, type ReturnState } from "./actions";

/** Props for {@link ReturnForm}. */
export interface ReturnFormProps {
  readonly skuId: string;
  readonly batchId?: string;
  /** Units in the chosen batch, the most that can come back from it. */
  readonly maxUnits: number;
  readonly suggestedReason: string;
}

const fieldClass =
  "h-13 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-md text-body";

/** The form. */
export function ReturnForm({ skuId, batchId, maxUnits, suggestedReason }: ReturnFormProps) {
  const [state, action, pending] = useActionState<ReturnState, FormData>(requestReturn, {});
  return (
    <form action={action} className="flex flex-col gap-gutter-md">
      <input type="hidden" name="skuId" value={skuId} />
      <input type="hidden" name="batchId" value={batchId ?? ""} />
      <label className="flex flex-col gap-gutter-xs">
        <span className="text-small font-semibold">Units to return</span>
        <input name="units" inputMode="numeric" defaultValue={maxUnits} className={fieldClass} />
      </label>
      <label className="flex flex-col gap-gutter-xs">
        <span className="text-small font-semibold">Why?</span>
        <input name="reason" defaultValue={suggestedReason} className={fieldClass} />
      </label>
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
      <Button type="submit" disabled={pending}>
        {pending ? "Sending…" : "Request return"}
      </Button>
    </form>
  );
}
