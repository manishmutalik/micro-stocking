/**
 * One open exception: what happened, when it is due, and its suggested fix as one button (design O1).
 * Every fix asks for a reason first (OPS-01). "Resolve" closes it with the reason when the fix was made
 * somewhere else.
 *
 * Feature: exceptions. App: Ops console. Rules: OPS-01, OPS-03.
 */
"use client";

import type { components } from "@microstock/api-client";
import { Button, Card, StatusBadge } from "@microstock/ui";
import { useActionState, useState } from "react";
import { fixException, type FixState } from "./actions";

type Entry = components["schemas"]["OpsExceptionView"];

/** A stockist ops can move an order to. */
export interface StockistOption {
  readonly id: string;
  readonly name: string;
}

/** Props for {@link ExceptionCard}. */
export interface ExceptionCardProps {
  readonly entry: Entry;
  readonly due: string;
  readonly stockists: readonly StockistOption[];
}

const causes = [
  ["CUSTOMER_UNAVAILABLE", "Customer not available"],
  ["WRONG_ADDRESS", "Wrong address"],
  ["REFUSED", "Refused by the customer"],
  ["CARRIER_DAMAGE", "Damaged by the carrier"],
  ["CARRIER_LOSS", "Lost by the carrier"],
  ["PACKING_ERROR", "Stockist packing error"],
  ["UNKNOWN", "Cause not known yet"],
] as const;

/** The card with its fix forms. */
export function ExceptionCard({ entry, due, stockists }: ExceptionCardProps) {
  const [state, action, pending] = useActionState<FixState, FormData>(fixException, {});
  const [mode, setMode] = useState<"fix" | "resolve">();
  const initialCause = typeof entry.data.cause === "string" ? entry.data.cause : "UNKNOWN";
  return (
    <Card>
      <div className="flex flex-col gap-gutter-sm">
        <div className="flex flex-wrap items-center justify-between gap-gutter-sm">
          <StatusBadge
            status={entry.kind === "STOCK_MISMATCH" ? "low_stock" : "issue"}
            label={entry.kindLabel}
          />
          <span className="text-caption text-on-surface-variant">{due}</span>
        </div>
        <h3 className="text-heading">{entry.title}</h3>
        <p className="text-small text-on-surface-variant">{entry.detail}</p>
        {mode ? (
          <form action={action} className="flex flex-col gap-gutter-sm">
            <input type="hidden" name="id" value={entry.id} />
            <input type="hidden" name="referenceId" value={entry.referenceId} />
            <input type="hidden" name="orderId" value={entry.orderId ?? ""} />
            <input type="hidden" name="action" value={mode === "fix" ? entry.suggestedAction : "RESOLVE"} />
            {mode === "fix" && entry.suggestedAction === "RESOLVE_FAILURE" ? (
              <label className="flex flex-col gap-gutter-xs text-caption">
                Cause (decides who pays)
                <select
                  name="cause"
                  defaultValue={initialCause}
                  className="h-11 rounded-sm border border-outline-variant px-gutter-md text-small"
                >
                  {causes.map(([value, label]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </select>
              </label>
            ) : null}
            {mode === "fix" && entry.suggestedAction === "REASSIGN" ? (
              <label className="flex flex-col gap-gutter-xs text-caption">
                Move to stockist
                <select
                  name="stockistId"
                  className="h-11 rounded-sm border border-outline-variant px-gutter-md text-small"
                >
                  {stockists.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name}
                    </option>
                  ))}
                </select>
              </label>
            ) : null}
            <label className="flex flex-col gap-gutter-xs text-caption">
              Reason (kept in the audit log)
              <input
                name="reason"
                required
                autoFocus
                className="h-11 rounded-sm border border-outline-variant px-gutter-md text-small"
              />
            </label>
            <div className="flex gap-gutter-sm">
              <Button type="submit" disabled={pending}>
                {mode === "fix" ? entry.suggestedLabel : "Resolve"}
              </Button>
              <Button type="button" variant="secondary" onClick={() => setMode(undefined)}>
                Cancel
              </Button>
            </div>
          </form>
        ) : (
          <div className="flex flex-wrap gap-gutter-sm">
            {entry.suggestedAction !== "REVIEW" ? (
              <Button type="button" onClick={() => setMode("fix")}>
                {entry.suggestedLabel}
              </Button>
            ) : null}
            <Button
              type="button"
              variant={entry.suggestedAction === "REVIEW" ? "primary" : "secondary"}
              onClick={() => setMode("resolve")}
            >
              {entry.suggestedAction === "REVIEW" ? entry.suggestedLabel : "Resolve"}
            </Button>
          </div>
        )}
        {state.error ? (
          <p role="alert" className="text-small text-on-rose">
            {state.error}
          </p>
        ) : null}
      </div>
    </Card>
  );
}
