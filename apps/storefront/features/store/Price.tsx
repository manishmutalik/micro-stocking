/**
 * A price as the backend gave it, with the MRP struck through when the selling price is lower.
 * Feature: store. App: Storefront.
 */
import { formatInr } from "@microstock/ui";

/** Selling price, and MRP when higher. */
export function Price({
  price,
  mrp,
  large = false,
}: {
  readonly price: number;
  readonly mrp: number;
  readonly large?: boolean;
}) {
  return (
    <span className="inline-flex items-baseline gap-gutter-sm tabular-nums">
      <span className={large ? "text-title" : "text-heading"}>{formatInr(price)}</span>
      {mrp > price && <s className="text-caption text-on-surface-variant">{formatInr(mrp)}</s>}
    </span>
  );
}
