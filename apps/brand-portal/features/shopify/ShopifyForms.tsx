/**
 * The interactive bits of the Shopify page: making a connection code, reading products again,
 * delivery options and pushing stock now. Each shows the backend's answer in plain words.
 *
 * Feature: shopify. App: Brand portal. Rules: BRP-04.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState } from "react";
import { makeLinkCode, pushStock, saveDeliveryOptions, syncProducts, type ShopifyFormState } from "./actions";
import { formatWhen } from "./format";

function Outcome({ state }: { readonly state: ShopifyFormState }) {
  if (state.error) {
    return (
      <p role="alert" className="text-small text-on-rose">
        {state.error}
      </p>
    );
  }
  return state.done ? (
    <p role="status" className="text-small text-on-sage">
      {state.done}
    </p>
  ) : null;
}

/** Makes a one-time code the brand pastes in the app inside Shopify. */
export function LinkCodeForm() {
  const [state, action, pending] = useActionState<ShopifyFormState>(makeLinkCode, {});
  return (
    <form action={action} className="flex flex-col gap-gutter-sm">
      {state.code ? (
        <div className="flex flex-col gap-gutter-xs rounded-button border border-outline-variant p-gutter-md">
          <span className="text-caption text-on-surface-variant">Your connection code</span>
          <span className="font-mono text-heading tracking-wider">{state.code}</span>
          <span className="text-caption text-on-surface-variant">
            Works once, until {state.expiresAt ? formatWhen(state.expiresAt) : "it expires"}.
          </span>
        </div>
      ) : null}
      <Outcome state={state} />
      <Button type="submit" disabled={pending} variant={state.code ? "secondary" : "primary"}>
        {pending ? "Making a code…" : state.code ? "Make a new code" : "Make a connection code"}
      </Button>
    </form>
  );
}

/** Reads the store's products again. */
export function SyncProductsForm() {
  const [state, action, pending] = useActionState<ShopifyFormState>(syncProducts, {});
  return (
    <form action={action} className="flex flex-col items-start gap-gutter-xs">
      <Button type="submit" variant="secondary" disabled={pending}>
        {pending ? "Reading…" : "Read products again"}
      </Button>
      <Outcome state={state} />
    </form>
  );
}

/** Sends stock to Shopify now. */
export function PushStockForm() {
  const [state, action, pending] = useActionState<ShopifyFormState>(pushStock, {});
  return (
    <form action={action} className="flex flex-col items-start gap-gutter-xs">
      <Button type="submit" variant="secondary" disabled={pending}>
        {pending ? "Queuing…" : "Update stock on Shopify now"}
      </Button>
      <Outcome state={state} />
    </form>
  );
}

/** Props for {@link DeliveryOptionsForm}. */
export interface DeliveryOptionsFormProps {
  readonly offerSameDay: boolean;
  readonly offerExpress: boolean;
  readonly sameDayRatePaise?: number | null;
  readonly expressRatePaise?: number | null;
  readonly defaultSameDayPaise: number;
  readonly defaultExpressPaise: number;
}

const fieldClass =
  "h-13 w-32 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-md text-body";

const rupees = (paise?: number | null) => (paise === null || paise === undefined ? "" : String(paise / 100));

/** Which delivery options the store's checkout shows, and what the shopper pays for each. */
export function DeliveryOptionsForm(props: DeliveryOptionsFormProps) {
  const [state, action, pending] = useActionState<ShopifyFormState, FormData>(saveDeliveryOptions, {});
  return (
    <form action={action} className="flex flex-col gap-gutter-md">
      <div className="flex flex-wrap items-end gap-gutter-md">
        <label className="flex h-13 w-60 items-center gap-gutter-sm">
          <input type="checkbox" name="offerSameDay" defaultChecked={props.offerSameDay} />
          <span className="text-small font-semibold">Same-day delivery</span>
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-caption text-on-surface-variant">Shopper pays (₹)</span>
          <input
            name="sameDayRate"
            inputMode="decimal"
            defaultValue={rupees(props.sameDayRatePaise)}
            placeholder={rupees(props.defaultSameDayPaise)}
            className={fieldClass}
          />
        </label>
      </div>
      <div className="flex flex-wrap items-end gap-gutter-md">
        <label className="flex h-13 w-60 items-center gap-gutter-sm">
          <input type="checkbox" name="offerExpress" defaultChecked={props.offerExpress} />
          <span className="text-small font-semibold">Express (within 2 hours)</span>
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-caption text-on-surface-variant">Shopper pays (₹)</span>
          <input
            name="expressRate"
            inputMode="decimal"
            defaultValue={rupees(props.expressRatePaise)}
            placeholder={rupees(props.defaultExpressPaise)}
            className={fieldClass}
          />
        </label>
      </div>
      <p className="text-caption text-on-surface-variant">
        Leave a price blank to charge the network&apos;s fee. Options only show for addresses we deliver to,
        when every item in the cart is matched and in stock nearby.
      </p>
      <Outcome state={state} />
      <Button type="submit" disabled={pending}>
        {pending ? "Saving…" : "Save delivery options"}
      </Button>
    </form>
  );
}
