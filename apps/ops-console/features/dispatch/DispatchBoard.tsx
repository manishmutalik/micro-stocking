/**
 * The dispatch board (design O3): the day's delivery slots, and for the chosen slot its trips in
 * columns (packing, ready, booked, picked up, delivered, failed), each card with the stockist, area,
 * carrier, drops and orders. Carrier shares over the last 7 days are shown against the cap (DSP-06).
 * Orders no stockist could take are listed for the exceptions inbox.
 *
 * Feature: dispatch. App: Ops console. Rules: DSP-04, DSP-05, DSP-06, DLV-01, DLV-05.
 */
import type { components } from "@microstock/api-client";
import { Card, StatusBadge, formatInr, type Status } from "@microstock/ui";
import Link from "next/link";
import { PlanButton } from "./PlanButton";
import { BookTripForm, SimulateButtons, type CarrierOption } from "./TripActions";

type Slot = components["schemas"]["SlotView"];
type Board = components["schemas"]["SlotBoardView"];
type Trip = components["schemas"]["BoardTripView"];

/** Props for {@link DispatchBoard}. */
export interface DispatchBoardProps {
  readonly date: string;
  readonly slots: readonly Slot[];
  readonly board?: Board;
  readonly carriers: readonly CarrierOption[];
  readonly timezone: string;
  readonly loadError?: string;
}

const columns: readonly { key: string; label: string; status: Status }[] = [
  { key: "PACKING", label: "Packing", status: "packing" },
  { key: "READY", label: "Ready", status: "assigned" },
  { key: "BOOKED", label: "Booked", status: "paid" },
  { key: "PICKED_UP", label: "Picked up", status: "picked_up" },
  { key: "DELIVERED", label: "Delivered", status: "delivered" },
  { key: "FAILED", label: "Failed", status: "failed" },
];

/** Groups the board's trips by column, in column order. */
export function byColumn(trips: readonly Trip[]): Record<string, Trip[]> {
  const grouped: Record<string, Trip[]> = Object.fromEntries(columns.map((c) => [c.key, [] as Trip[]]));
  trips.forEach((t) => (grouped[t.column] ??= []).push(t));
  return grouped;
}

/** The board. */
export function DispatchBoard({ date, slots, board, carriers, timezone, loadError }: DispatchBoardProps) {
  const time = (iso: string) =>
    new Date(iso).toLocaleTimeString("en-IN", { timeZone: timezone, hour: "numeric", minute: "2-digit" });
  const window = (s: Slot) => `${s.windowStart.slice(0, 5)}–${s.windowEnd.slice(0, 5)}`;
  const grouped = board ? byColumn(board.trips) : {};
  const names = Object.fromEntries(carriers.map((c) => [c.code, c.name]));
  return (
    <main className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
      <header className="flex flex-wrap items-end justify-between gap-gutter-lg">
        <div className="flex flex-col gap-gutter-xs">
          <h1 className="text-title">Dispatch</h1>
          <form className="flex items-center gap-gutter-sm text-small">
            <label htmlFor="date">Day</label>
            <input
              id="date"
              type="date"
              name="date"
              defaultValue={date}
              className="h-10 rounded-sm border border-outline-variant px-gutter-sm"
            />
            <button type="submit" className="underline">
              Show
            </button>
          </form>
        </div>
        {board ? <PlanButton slotId={board.slot.id} planned={!!board.slot.plannedAt} /> : null}
      </header>
      {loadError ? (
        <p role="alert" className="text-small text-on-rose">
          {loadError}
        </p>
      ) : null}
      <nav aria-label="Delivery slots" className="flex flex-wrap gap-gutter-sm">
        {slots.length === 0 ? (
          <p className="text-small text-on-surface-variant">No orders for this day yet.</p>
        ) : null}
        {slots.map((s) => (
          <Link
            key={s.id}
            href={`/dispatch?date=${date}&slot=${s.id}`}
            aria-current={s.id === board?.slot.id ? "true" : undefined}
            className="flex flex-col rounded-card border border-outline bg-surface-container-lowest px-gutter-lg py-gutter-sm text-small aria-[current=true]:border-primary aria-[current=true]:bg-primary-tint"
          >
            <span className="font-semibold">
              {s.kind === "EXPRESS" ? "Express" : "Same day"} · {window(s)}
            </span>
            <span className="text-on-surface-variant">
              {s.packed} of {s.orders} packed ·{" "}
              {s.plannedAt ? `planned ${time(s.plannedAt)}` : `plans at ${time(s.planAt)}`}
            </span>
          </Link>
        ))}
      </nav>
      {board ? (
        <>
          <Card>
            <h2 className="text-heading mb-gutter-sm">Carrier share, last 7 days</h2>
            <p className="mb-gutter-md text-caption text-on-surface-variant">
              No carrier gets more than {board.maxShareBps / 100}% of trips.
            </p>
            <div className="flex flex-col gap-gutter-sm">
              {Object.keys(board.carrierShares).length === 0 ? (
                <p className="text-small text-on-surface-variant">No trips yet.</p>
              ) : null}
              {Object.entries(board.carrierShares).map(([code, bps]) => (
                <div
                  key={code}
                  className="grid grid-cols-[8rem_1fr_3rem] items-center gap-gutter-sm text-small"
                >
                  <span>{names[code] ?? code}</span>
                  <div className="relative h-3 rounded-full bg-surface-container-low">
                    <div
                      className={`h-3 rounded-full ${bps > board.maxShareBps ? "bg-on-rose" : "bg-primary"}`}
                      style={{ width: `${Math.min(100, bps / 100)}%` }}
                    />
                    <div
                      className="absolute top-[-3px] h-[18px] w-px bg-on-surface"
                      style={{ left: `${board.maxShareBps / 100}%` }}
                    />
                  </div>
                  <span className="text-right">{Math.round(bps / 100)}%</span>
                </div>
              ))}
            </div>
          </Card>
          {board.unassigned.length > 0 ? (
            <p role="alert" className="text-small text-on-rose">
              No stockist could take {board.unassigned.join(", ")}. See{" "}
              <Link href="/exceptions" className="underline">
                Exceptions
              </Link>
              .
            </p>
          ) : null}
          <div className="grid grid-cols-1 gap-gutter-lg md:grid-cols-3 2xl:grid-cols-6">
            {columns.map((column) => (
              <section key={column.key} aria-label={column.label} className="flex flex-col gap-gutter-sm">
                <h2 className="flex items-center gap-gutter-sm text-heading">
                  <StatusBadge status={column.status} label={column.label} />
                  <span className="text-small text-on-surface-variant">
                    {grouped[column.key]?.length ?? 0}
                  </span>
                </h2>
                {(grouped[column.key] ?? []).map((trip, i) => (
                  <TripCard
                    key={trip.id ?? `${column.key}-${i}`}
                    trip={trip}
                    carriers={carriers}
                    names={names}
                  />
                ))}
              </section>
            ))}
          </div>
        </>
      ) : null}
    </main>
  );
}

function TripCard({
  trip,
  carriers,
  names,
}: {
  readonly trip: Trip;
  readonly carriers: readonly CarrierOption[];
  readonly names: Record<string, string>;
}) {
  const carrier = trip.carrierCode ? (names[trip.carrierCode] ?? trip.carrierCode) : undefined;
  return (
    <div className="flex flex-col gap-gutter-xs rounded-card border border-outline bg-surface-container-lowest p-gutter-md text-small">
      <span className="font-semibold">
        {trip.tripCode ?? (trip.column === "PACKING" ? "Being packed" : "Preview")} · {trip.stockistName}
      </span>
      <span className="text-on-surface-variant">
        {trip.areaName} · {trip.drops === 1 ? "1 drop" : `${trip.drops} drops`}
        {carrier ? ` · ${carrier}` : ""}
        {trip.pricePaise ? ` · ${formatInr(trip.pricePaise)}` : ""}
      </span>
      <span>{trip.orders.join(", ")}</span>
      {trip.id && trip.column === "READY" ? (
        <BookTripForm tripId={trip.id} plannedCarrier={trip.carrierCode} carriers={carriers} />
      ) : null}
      {trip.id && trip.carrierCode === "fake" && (trip.column === "BOOKED" || trip.column === "PICKED_UP") ? (
        <SimulateButtons tripId={trip.id} column={trip.column} />
      ) : null}
    </div>
  );
}
