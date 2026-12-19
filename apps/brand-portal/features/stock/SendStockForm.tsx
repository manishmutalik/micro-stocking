/**
 * "Send stock": one product, batch and expiry; the system suggests how many units each verified
 * stockist should get (whole cartons, most to whoever holds least), the brand adjusts, and one
 * delivery per stockist is created with its QR labels.
 *
 * Feature: stock. App: Brand portal. Rules: INV-02 (expiry checked by the backend before anything is
 * created), IDN-02 (only verified stockists are offered), BRP-04.
 */
"use client";

import { Button, Card } from "@microstock/ui";
import { useActionState, useState } from "react";
import { sendStock, suggestSplit, type SendState } from "./actions";

/** A product the brand can send. */
export interface SendableSku {
  readonly id: string;
  readonly name: string;
  readonly packSize: string;
}

/** Props for {@link SendStockForm}. */
export interface SendStockFormProps {
  readonly skus: readonly SendableSku[];
  /** INV-02: the earliest expiry date stockists accept today (from the backend's settings). */
  readonly minExpiry: string;
  /** INV-02: `shelfLife.minMonthsAtReceiving`, for the hint. */
  readonly minMonths: number;
}

const fieldClass =
  "h-13 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-md text-body";

/** The form. */
export function SendStockForm({ skus, minExpiry, minMonths }: SendStockFormProps) {
  const [line, setLine] = useState({
    skuId: skus[0]?.id ?? "",
    units: "48",
    unitsPerCarton: "24",
    batchNumber: "",
    expiryDate: "",
  });
  const [split, splitAction, splitting] = useActionState<SendState, FormData>(async (state, form) => {
    const result = await suggestSplit(state, form);
    setUnits(
      Object.fromEntries((result.split ?? []).map((row) => [row.stockistId, String(row.suggestedUnits)])),
    );
    return result;
  }, {});
  const [sent, sendAction, sending] = useActionState<SendState, FormData>(sendStock, {});
  const [units, setUnits] = useState<Record<string, string>>({});
  const set = (key: keyof typeof line) => (e: { target: { value: string } }) =>
    setLine({ ...line, [key]: e.target.value });
  const total = Object.values(units).reduce((sum, u) => sum + (Number(u) || 0), 0);
  const error = sent.error ?? split.error;

  return (
    <form className="flex flex-col gap-gutter-xl">
      <Card className="grid gap-gutter-md md:grid-cols-2">
        <label className="flex flex-col gap-gutter-xs md:col-span-2">
          <span className="text-small font-semibold">Product</span>
          <select name="skuId" value={line.skuId} onChange={set("skuId")} className={fieldClass}>
            {skus.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name} · {s.packSize}
              </option>
            ))}
          </select>
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-small font-semibold">Units to send</span>
          <input
            name="units"
            inputMode="numeric"
            value={line.units}
            onChange={set("units")}
            className={fieldClass}
          />
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-small font-semibold">Units per carton</span>
          <input
            name="unitsPerCarton"
            inputMode="numeric"
            value={line.unitsPerCarton}
            onChange={set("unitsPerCarton")}
            className={fieldClass}
          />
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-small font-semibold">Batch number</span>
          <input
            name="batchNumber"
            value={line.batchNumber}
            onChange={set("batchNumber")}
            className={fieldClass}
            placeholder="As printed on the packs"
          />
        </label>
        <label className="flex flex-col gap-gutter-xs">
          <span className="text-small font-semibold">Expiry date</span>
          <input
            name="expiryDate"
            type="date"
            min={minExpiry}
            value={line.expiryDate}
            onChange={set("expiryDate")}
            className={fieldClass}
          />
          <span className="text-caption text-on-surface-variant">
            Stockists accept stock expiring on or after {minExpiry} (at least {minMonths} months of shelf life
            left when it arrives).
          </span>
        </label>
        <div className="md:col-span-2">
          <Button variant="secondary" type="submit" formAction={splitAction} disabled={splitting}>
            {splitting ? "Working it out…" : "Suggest a split"}
          </Button>
        </div>
      </Card>

      {split.split ? (
        <Card className="flex flex-col gap-gutter-md">
          <h2 className="text-heading">Who gets what</h2>
          <p className="text-small text-on-surface-variant">
            Whole cartons, most to stockists who hold the least of this product. Change any number.
          </p>
          <ul className="flex flex-col divide-y divide-outline">
            {split.split.map((row) => (
              <li
                key={row.stockistId}
                className="flex items-center justify-between gap-gutter-md py-gutter-sm"
              >
                <span className="flex flex-col">
                  <span className="text-small font-semibold">{row.stockistName}</span>
                  <span className="text-caption text-on-surface-variant">
                    {row.areaName ?? ""} · holds {row.currentUnits} now
                  </span>
                </span>
                <input
                  aria-label={`Units for ${row.stockistName}`}
                  name={`units:${row.stockistId}`}
                  inputMode="numeric"
                  value={units[row.stockistId] ?? "0"}
                  onChange={(e) => setUnits({ ...units, [row.stockistId]: e.target.value })}
                  className={`${fieldClass} w-28 text-right`}
                />
              </li>
            ))}
          </ul>
          <p className="text-small">
            {total} of {line.units} units allocated
          </p>
          <Button type="submit" formAction={sendAction} disabled={sending || total === 0}>
            {sending ? "Creating…" : "Create deliveries and print labels"}
          </Button>
        </Card>
      ) : null}

      {error ? (
        <p role="alert" className="text-small text-on-rose">
          {error}
        </p>
      ) : null}
    </form>
  );
}
