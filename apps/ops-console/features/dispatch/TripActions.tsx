/**
 * The buttons on a trip card: "Book" for a planned trip (manual carriers need the booking ID from
 * their app, DLV-05) and, for trips on the test carrier, buttons that make it report progress.
 *
 * Feature: dispatch. App: Ops console. Rules: DLV-01, DLV-05, OPS-01.
 */
"use client";

import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { bookTrip, simulateCarrier, type BoardState } from "./actions";

/** A carrier ops can book. */
export interface CarrierOption {
  readonly code: string;
  readonly name: string;
  readonly mode: string;
}

/** Props for {@link BookTripForm}. */
export interface BookTripFormProps {
  readonly tripId: string;
  readonly plannedCarrier?: string | null;
  readonly carriers: readonly CarrierOption[];
}

/** "Book" opens the booking form. */
export function BookTripForm({ tripId, plannedCarrier, carriers }: BookTripFormProps) {
  const [state, action, pending] = useActionState<BoardState, FormData>(bookTrip, {});
  const [open, setOpen] = useState(false);
  const [carrier, setCarrier] = useState(plannedCarrier ?? carriers[0]?.code ?? "");
  const manual = carriers.find((c) => c.code === carrier)?.mode === "MANUAL";
  if (!open) {
    return (
      <Button type="button" onClick={() => setOpen(true)}>
        Book
      </Button>
    );
  }
  return (
    <form action={action} className="flex flex-col gap-gutter-xs text-caption">
      <input type="hidden" name="tripId" value={tripId} />
      <label className="flex flex-col gap-gutter-xs">
        Carrier
        <select
          name="carrierCode"
          value={carrier}
          onChange={(e) => setCarrier(e.target.value)}
          className="h-10 rounded-sm border border-outline-variant px-gutter-sm text-small"
        >
          {carriers.map((c) => (
            <option key={c.code} value={c.code}>
              {c.name}
              {c.mode === "MANUAL" ? " (book in its app)" : ""}
            </option>
          ))}
        </select>
      </label>
      {manual ? (
        <>
          <label className="flex flex-col gap-gutter-xs">
            Booking ID from the carrier&apos;s app
            <input
              name="externalId"
              required
              className="h-10 rounded-sm border border-outline-variant px-gutter-sm text-small"
            />
          </label>
          <label className="flex flex-col gap-gutter-xs">
            Price (₹)
            <input
              name="priceRupees"
              inputMode="decimal"
              className="h-10 rounded-sm border border-outline-variant px-gutter-sm text-small"
            />
          </label>
        </>
      ) : null}
      <label className="flex flex-col gap-gutter-xs">
        Reason
        <input
          name="reason"
          required
          defaultValue="Booked from the dispatch board"
          className="h-10 rounded-sm border border-outline-variant px-gutter-sm text-small"
        />
      </label>
      <div className="flex gap-gutter-xs">
        <Button type="submit" disabled={pending}>
          Book
        </Button>
        <Button type="button" variant="secondary" onClick={() => setOpen(false)}>
          Cancel
        </Button>
      </div>
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
    </form>
  );
}

/** Buttons that make the test carrier report the next step. */
export function SimulateButtons({ tripId, column }: { readonly tripId: string; readonly column: string }) {
  const [state, action, pending] = useActionState<BoardState, FormData>(simulateCarrier, {});
  const steps = column === "BOOKED" ? (["PICKED_UP"] as const) : (["DELIVERED", "FAILED"] as const);
  const labels = { PICKED_UP: "Rider picked up", DELIVERED: "Delivered", FAILED: "Delivery failed" };
  return (
    <form action={action} className="flex flex-wrap items-center gap-gutter-xs">
      <input type="hidden" name="tripId" value={tripId} />
      <span className="text-caption text-on-surface-variant">Test carrier:</span>
      {steps.map((s) => (
        <Button key={s} type="submit" name="status" value={s} variant="secondary" disabled={pending}>
          {labels[s]}
        </Button>
      ))}
      {state.error ? (
        <p role="alert" className="text-small text-on-rose">
          {state.error}
        </p>
      ) : null}
    </form>
  );
}
