/**
 * Status pill: tint background, deep text, always with a word (colour never carries meaning alone).
 * Module: packages/ui. Rules: STF-06 (status colours are the same for every brand).
 */
import { statusHue, type Hue, type Status } from "../tokens.ts";

const pillClasses: Record<Hue, string> = {
  primary: "bg-primary-tint text-on-primary",
  sage: "bg-sage-tint text-on-sage",
  peach: "bg-peach-tint text-on-peach",
  butter: "bg-butter-tint text-on-butter",
  sky: "bg-sky-tint text-on-sky",
  rose: "bg-rose-tint text-on-rose",
};

/** Props for {@link StatusBadge}. */
export interface StatusBadgeProps {
  /** Which status; decides the colour. */
  readonly status: Status;
  /** The word shown, e.g. "Delivered". Required so meaning never relies on colour. */
  readonly label: string;
}

/** A rounded status pill in the fixed status colour. */
export function StatusBadge({ status, label }: StatusBadgeProps) {
  return (
    <span
      data-status={status}
      className={`${pillClasses[statusHue[status]]} inline-flex w-fit items-center rounded-full px-gutter-md py-gutter-xs text-small`}
    >
      {label}
    </span>
  );
}
