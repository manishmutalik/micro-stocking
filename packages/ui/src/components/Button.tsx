/**
 * Primary and secondary buttons (design system: 14px radius, 52px tall on web, 56px in the
 * stockist app). Module: packages/ui.
 */
import type { ButtonHTMLAttributes } from "react";

/** Props for {@link Button}. */
export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  /** `primary` is the one main action on a screen; `secondary` is everything else. */
  readonly variant?: "primary" | "secondary";
  /** `stockist` uses the larger 56px touch target (STK-02). */
  readonly size?: "web" | "stockist";
}

/** A button styled with the design tokens; brand themes recolour `primary` (STF-06). */
export function Button({ variant = "primary", size = "web", className = "", ...props }: ButtonProps) {
  const height = size === "stockist" ? "h-14 text-body-stockist" : "h-13 text-body";
  const colour =
    variant === "primary"
      ? "bg-primary text-on-primary"
      : "bg-surface-container-lowest text-on-surface border border-outline";
  return (
    <button
      type="button"
      className={`${height} ${colour} rounded-button px-gutter-xl font-semibold transition-colors disabled:opacity-50 ${className}`}
      {...props}
    />
  );
}
