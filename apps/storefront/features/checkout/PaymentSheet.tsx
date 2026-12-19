"use client";
/**
 * The payment step. With the demo gateway it stands in for the gateway's own UPI screen: it shows
 * the brand, the amount from the backend and a clear "demo" label, and completes the payment
 * without moving money. TODO(step 4 follow-up): open Razorpay Checkout when that gateway is set.
 *
 * Feature: checkout. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import { useState } from "react";
import { completeDemoPayment, type Checkout } from "./actions";

/** Full-screen payment sheet. */
export function PaymentSheet({
  brandName,
  checkout,
  onPaid,
}: {
  readonly brandName: string;
  readonly checkout: Checkout;
  readonly onPaid: () => void;
}) {
  const [method, setMethod] = useState<"UPI" | "CARD">("UPI");
  const [state, setState] = useState<"choose" | "paying" | "done">("choose");
  const [error, setError] = useState<string | undefined>();

  const pay = async () => {
    setState("paying");
    setError(undefined);
    const result = await completeDemoPayment(checkout.payment.id, method);
    if ("error" in result) {
      setState("choose");
      setError(result.error);
      return;
    }
    setState("done");
    setTimeout(onPaid, 900);
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-on-surface/40 md:items-center"
      role="dialog"
      aria-modal="true"
      aria-label="Payment"
    >
      <div className="animate-sheet flex w-full max-w-md flex-col gap-gutter-lg rounded-t-card bg-surface-container-lowest p-card-pad pb-[max(24px,env(safe-area-inset-bottom))] md:rounded-card">
        <div className="mx-auto h-1.5 w-12 rounded-full bg-outline-variant" />
        {state === "done" ? (
          <div className="flex flex-col items-center gap-gutter-md py-section text-center" role="status">
            <span className="flex h-16 w-16 items-center justify-center rounded-full bg-sage-tint text-on-sage">
              <svg aria-hidden="true" viewBox="0 0 24 24" className="h-8 w-8 fill-current">
                <path d="M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z" />
              </svg>
            </span>
            <p className="text-title">Payment received</p>
            <p className="text-body text-on-surface-variant">Opening your order…</p>
          </div>
        ) : (
          <>
            <div className="flex items-start justify-between">
              <div className="flex flex-col">
                <span className="text-caption text-on-surface-variant">Paying</span>
                <span className="font-brand text-title">{brandName}</span>
              </div>
              <span className="rounded-full bg-butter-tint px-gutter-md py-gutter-xs text-caption text-on-butter">
                Demo payment
              </span>
            </div>
            <div className="flex flex-col items-center gap-gutter-xs rounded-card bg-surface-container-low py-gutter-xl">
              <span className="text-caption text-on-surface-variant">Amount</span>
              <span className="text-display tabular-nums">{formatInr(checkout.payment.amountPaise)}</span>
            </div>
            <div className="grid grid-cols-2 gap-gutter-md" role="radiogroup" aria-label="Pay with">
              {(["UPI", "CARD"] as const).map((m) => (
                <button
                  key={m}
                  type="button"
                  role="radio"
                  aria-checked={method === m}
                  onClick={() => setMethod(m)}
                  className={`flex h-16 items-center justify-center gap-gutter-sm rounded-button border-2 text-body font-semibold ${method === m ? "border-primary bg-primary-tint" : "border-outline"}`}
                >
                  {m === "UPI" ? "UPI app" : "Card"}
                </button>
              ))}
            </div>
            {error && <p className="text-small text-on-rose">{error}</p>}
            <button
              type="button"
              disabled={state === "paying"}
              onClick={() => void pay()}
              className="flex h-13 w-full items-center justify-center rounded-button bg-primary text-body font-semibold text-on-primary disabled:opacity-60"
            >
              {state === "paying"
                ? "Waiting for your bank…"
                : `Pay ${formatInr(checkout.payment.amountPaise)}`}
            </button>
            <p className="text-center text-caption text-on-surface-variant">
              This is a demo: no money moves. Your items are held for you while you pay.
            </p>
          </>
        )}
      </div>
    </div>
  );
}
