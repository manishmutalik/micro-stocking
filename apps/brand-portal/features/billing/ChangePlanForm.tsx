/**
 * Moves a Storefront brand to the Fulfil plan, after one more tap to confirm.
 *
 * Feature: billing. App: Brand portal. Rules: CAT-05 (from the next billing month), BRP-02.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { type ChangePlanState, moveToFulfil } from "./actions";

/** The change-plan button. `fulfilPrice` is Fulfil's monthly price, e.g. "₹7,500". */
export function ChangePlanForm({ fulfilPrice }: { readonly fulfilPrice: string }) {
  const [asking, setAsking] = useState(false);
  const [state, action, pending] = useActionState<ChangePlanState>(moveToFulfil, {});
  if (!asking) {
    return (
      <Button variant="secondary" onClick={() => setAsking(true)}>
        Change plan
      </Button>
    );
  }
  return (
    <form action={action} className="flex max-w-md flex-col gap-gutter-sm">
      <p className="text-small">
        Move to Fulfil for {fulfilPrice} a month, from the 1st of next month? Orders then come from your
        Shopify store. Your products, stock and stockists stay as they are. You can&apos;t move back yourself.
      </p>
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
      <div className="flex flex-wrap gap-gutter-sm">
        <Button type="submit" disabled={pending}>
          {pending ? "Changing…" : "Move to Fulfil"}
        </Button>
        <Button variant="secondary" onClick={() => setAsking(false)}>
          Keep Storefront
        </Button>
      </div>
    </form>
  );
}
