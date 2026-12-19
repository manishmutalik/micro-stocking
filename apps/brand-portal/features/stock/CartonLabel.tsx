/**
 * One printable carton label: a QR code of the label code (scanned by the stockist app's receive
 * screen) and the same code in large text, with product, units, batch, expiry and destination.
 *
 * Feature: stock. App: Brand portal (handover `stock`: "print QR labels").
 */
import "server-only";
import type { components } from "@microstock/api-client";
import QRCode from "qrcode";
import { formatDate } from "./format";

type Carton = components["schemas"]["CartonView"];

/** Props for {@link CartonLabel}. */
export interface CartonLabelProps {
  readonly carton: Carton;
  readonly brandName: string;
  readonly stockistName: string;
  readonly areaName?: string | null;
  readonly of: number;
}

/** A label, about 10 × 6 cm on paper. */
export async function CartonLabel({ carton, brandName, stockistName, areaName, of }: CartonLabelProps) {
  // Error correction "M" survives a scuffed carton; the code alone identifies the carton.
  const svg = await QRCode.toString(carton.labelCode, { type: "svg", errorCorrectionLevel: "M", margin: 1 });
  return (
    <article className="flex break-inside-avoid gap-gutter-md rounded-card border border-on-surface p-gutter-md">
      <div
        className="h-32 w-32 shrink-0"
        aria-label={`QR code ${carton.labelCode}`}
        dangerouslySetInnerHTML={{ __html: svg }}
      />
      <div className="flex min-w-0 flex-col gap-gutter-xs">
        <span className="font-mono text-heading tracking-wider">{carton.labelCode}</span>
        <span className="text-small font-semibold">
          {carton.skuName} · {carton.packSize}
        </span>
        <span className="text-small">
          {carton.expectedUnits} units · Batch {carton.batchNumber} · Exp {formatDate(carton.expiryDate)}
        </span>
        <span className="text-caption">
          {brandName} → {stockistName}
          {areaName ? `, ${areaName}` : ""} · carton {carton.position + 1} of {of}
        </span>
      </div>
    </article>
  );
}
