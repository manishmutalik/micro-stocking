"use client";
/**
 * The sticky bar that appears once something is in the cart (design S1): item count, the
 * backend's items total, and the way to the cart. Feature: store. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import Link from "next/link";
import { useCart } from "@/features/cart/CartProvider";

/** Shown at the bottom of the store and product pages. */
export function CartBar({ slug }: { readonly slug: string }) {
  const { cart, saving, error } = useCart();
  if (!cart || cart.itemCount === 0) {
    return error ? <ErrorToast message={error} /> : null;
  }
  return (
    <div className="fixed inset-x-0 bottom-0 z-30 border-t border-outline bg-surface-container-lowest/95 shadow-whisper backdrop-blur">
      {error && (
        <p className="bg-rose-tint px-card-pad py-gutter-sm text-center text-small text-on-rose">{error}</p>
      )}
      <div className="mx-auto flex max-w-4xl items-center justify-between gap-gutter-md px-card-pad pt-gutter-md pb-[max(16px,env(safe-area-inset-bottom))]">
        <div className={`flex flex-col transition-opacity ${saving ? "opacity-60" : ""}`}>
          <span className="text-caption text-on-surface-variant tabular-nums">
            {cart.itemCount} {cart.itemCount === 1 ? "item" : "items"} in bag
          </span>
          <span className="text-title tabular-nums">{formatInr(cart.itemsPaise)}</span>
        </div>
        <Link
          href={`/${slug}/cart`}
          className="inline-flex h-13 items-center gap-gutter-sm rounded-button bg-primary px-gutter-xl text-body font-semibold text-on-primary transition-[filter] duration-state-change hover:brightness-95"
        >
          View cart
          <span aria-hidden="true">→</span>
        </Link>
      </div>
    </div>
  );
}

function ErrorToast({ message }: { readonly message: string }) {
  return (
    <p
      role="alert"
      className="fixed inset-x-card-pad bottom-gutter-lg z-30 mx-auto max-w-md rounded-button bg-rose-tint px-gutter-lg py-gutter-md text-center text-small text-on-rose"
    >
      {message}
    </p>
  );
}
