/**
 * "Plan trips now": plans the slot's packed orders into trips before the automatic plan time (DSP-04).
 *
 * Feature: dispatch. App: Ops console. Rules: DSP-04, OPS-01.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { planSlot, type BoardState } from "./actions";

/** The plan button with its result. */
export function PlanButton({ slotId, planned }: { readonly slotId: string; readonly planned: boolean }) {
  const [state, action, pending] = useActionState<BoardState, FormData>(planSlot, {});
  return (
    <form action={action} className="flex items-center gap-gutter-sm">
      <input type="hidden" name="slotId" value={slotId} />
      <Button type="submit" disabled={pending}>
        {planned ? "Plan late packs" : "Plan trips now"}
      </Button>
      {state.error ? (
        <span role="alert" className="text-small text-on-rose">
          {state.error}
        </span>
      ) : state.done ? (
        <span className="text-small text-on-surface-variant">{state.done}</span>
      ) : null}
    </form>
  );
}
