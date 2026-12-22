/**
 * The Finance page's forms: payouts, invoice payments and the billing switches.
 *
 * Feature: finance. App: Ops console. Rules: OPS-01 (a reason every time), OPS-02 (the backend refuses
 * anyone but an admin for payouts and switches).
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { type FinanceActionState, invoiceReceived, runPayouts, saveSwitch } from "./actions";

const field =
  "h-10 rounded-sm border border-outline-variant bg-surface-container-lowest px-gutter-md text-small";

function Outcome({ state }: { readonly state: FinanceActionState }) {
  if (state.error) {
    return (
      <span role="alert" className="text-small text-on-rose">
        {state.error}
      </span>
    );
  }
  return state.done ? (
    <span role="status" className="text-small text-on-sage">
      {state.done}
    </span>
  ) : null;
}

function Reason({ placeholder }: { readonly placeholder: string }) {
  return (
    <label className="flex min-w-48 flex-1 flex-col gap-gutter-xs text-caption">
      Reason (kept in the audit log)
      <input name="reason" required placeholder={placeholder} className={field} />
    </label>
  );
}

/** Runs brand payouts, or stockist payouts for `month`. */
export function RunPayoutsForm({
  cityId,
  kind,
  month,
  label,
  disabled,
}: {
  readonly cityId: string;
  readonly kind: "BRANDS" | "STOCKISTS";
  readonly month?: string;
  readonly label: string;
  readonly disabled?: boolean;
}) {
  const [state, action, pending] = useActionState<FinanceActionState, FormData>(runPayouts, {});
  return (
    <form action={action} className="flex flex-wrap items-end gap-gutter-sm">
      <input type="hidden" name="cityId" value={cityId} />
      <input type="hidden" name="kind" value={kind} />
      {month ? <input type="hidden" name="month" value={month} /> : null}
      <Reason placeholder={kind === "BRANDS" ? "Weekly payout" : "Monthly pay"} />
      <Button type="submit" disabled={pending || disabled}>
        {pending ? "Sending…" : label}
      </Button>
      <Outcome state={state} />
    </form>
  );
}

/** Records a brand's payment of its invoice. */
export function InvoiceReceivedForm({ statementId }: { readonly statementId: string }) {
  const [state, action, pending] = useActionState<FinanceActionState, FormData>(invoiceReceived, {});
  const [open, setOpen] = useState(false);
  if (!open) {
    return (
      <button type="button" className="text-small text-on-primary underline" onClick={() => setOpen(true)}>
        Mark as received
      </button>
    );
  }
  return (
    <form action={action} className="flex flex-wrap items-center gap-gutter-sm">
      <input type="hidden" name="statementId" value={statementId} />
      <input name="reason" required aria-label="Reason" placeholder="Bank reference" className={field} />
      <button type="submit" disabled={pending} className="text-small font-semibold text-on-primary underline">
        Save
      </button>
      <Outcome state={state} />
    </form>
  );
}

/** A choice between two or more ways of working. */
export interface SwitchOption {
  readonly value: string;
  readonly label: string;
}

/** Props for {@link SwitchForm}. */
export interface SwitchFormProps {
  /** The Business setting. */
  readonly settingKey: string;
  readonly title: string;
  readonly help: string;
  /** Current raw value; undefined while unset. */
  readonly value?: string;
  /** The choices; leave out for a percentage. */
  readonly options?: readonly SwitchOption[];
}

/** One switch (radio buttons) or rate (a percentage; blank means off). */
export function SwitchForm({ settingKey, title, help, value, options }: SwitchFormProps) {
  const [state, action, pending] = useActionState<FinanceActionState, FormData>(saveSwitch, {});
  return (
    <form
      action={action}
      className="flex flex-col gap-gutter-sm border-t border-outline-variant pt-gutter-md"
    >
      <input type="hidden" name="key" value={settingKey} />
      <div className="flex flex-col">
        <span className="text-small font-semibold">{title}</span>
        <span className="text-caption text-on-surface-variant">{help}</span>
      </div>
      {options ? (
        // The key resets the choice after a save, when the page brings the stored value.
        <div key={value} className="flex flex-col gap-gutter-xs" role="radiogroup" aria-label={title}>
          {options.map((o) => (
            <label key={o.value} className="flex items-center gap-gutter-sm text-small">
              <input type="radio" name="value" value={o.value} defaultChecked={o.value === value} />
              {o.label}
            </label>
          ))}
        </div>
      ) : (
        <label className="flex items-center gap-gutter-sm text-small">
          <input
            key={value}
            name="percent"
            inputMode="decimal"
            aria-label={title}
            defaultValue={value === undefined ? "" : String(Number(value) / 100)}
            placeholder="off"
            className={`${field} w-24`}
          />
          %
        </label>
      )}
      <div className="flex flex-wrap items-end gap-gutter-sm">
        <Reason placeholder="Confirmed with our accountant" />
        <Button type="submit" variant="secondary" disabled={pending}>
          Save
        </Button>
        <Outcome state={state} />
      </div>
    </form>
  );
}
