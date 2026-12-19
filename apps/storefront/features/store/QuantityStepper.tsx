"use client";
/**
 * The − 1 + stepper and the one-tap round "+" (design S1/S2). Feature: store. App: Storefront.
 */

interface Props {
  readonly name: string;
  readonly quantity: number;
  readonly onChange: (quantity: number) => void;
  readonly size?: "sm" | "lg";
}

/** Shows a round "+" until the item is in the cart, then a stepper. */
export function QuantityStepper({ name, quantity, onChange, size = "sm" }: Props) {
  const button = size === "lg" ? "h-12 w-12 text-title" : "h-9 w-9 text-heading";
  if (quantity === 0) {
    return (
      <button
        type="button"
        aria-label={`Add ${name} to cart`}
        onClick={() => onChange(1)}
        className={`${button} flex items-center justify-center rounded-full bg-primary text-on-primary shadow-whisper transition-transform duration-state-change active:scale-95`}
      >
        <span aria-hidden="true">+</span>
      </button>
    );
  }
  return (
    <div className="inline-flex items-center gap-gutter-xs rounded-full border border-outline bg-surface-container-low p-gutter-xs">
      <button
        type="button"
        aria-label={`Remove one ${name}`}
        onClick={() => onChange(quantity - 1)}
        className={`${button} flex items-center justify-center rounded-full border border-outline bg-surface-container-lowest text-on-surface active:scale-95`}
      >
        <span aria-hidden="true">−</span>
      </button>
      <span className="min-w-6 text-center text-small tabular-nums" aria-live="polite">
        {quantity}
      </span>
      <button
        type="button"
        aria-label={`Add one more ${name}`}
        onClick={() => onChange(quantity + 1)}
        className={`${button} flex items-center justify-center rounded-full bg-primary text-on-primary active:scale-95`}
      >
        <span aria-hidden="true">+</span>
      </button>
    </div>
  );
}
