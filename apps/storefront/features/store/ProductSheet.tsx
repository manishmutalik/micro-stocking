"use client";
/**
 * Product details as a bottom sheet over the store page (design S2): large photo, name, price,
 * description, quantity stepper and one button. Closes on the backdrop, Escape or the handle.
 *
 * Feature: store. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import { useEffect, useState } from "react";
import type { StorefrontProduct } from "@/lib/backend";
import { imageSrc } from "@/lib/images";
import { useCart } from "@/features/cart/CartProvider";
import { Price } from "./Price";
import { QuantityStepper } from "./QuantityStepper";

/** The sheet for one product. */
export function ProductSheet({
  product,
  onClose,
}: {
  readonly product: StorefrontProduct;
  readonly onClose: () => void;
}) {
  const { quantityOf, setQuantity } = useCart();
  const inCart = quantityOf(product.id);
  const [quantity, setLocal] = useState(Math.max(1, inCart));

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => event.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      window.removeEventListener("keydown", onKey);
      document.body.style.overflow = overflow;
    };
  }, [onClose]);

  // STF-03: the button shows the backend's unit price and the quantity, never a sum made here.
  const label = inCart > 0 ? "Update cart" : "Add to cart";

  return (
    <div
      className="fixed inset-0 z-40 flex items-end justify-center md:items-center"
      role="dialog"
      aria-modal="true"
      aria-label={product.name}
    >
      <button
        type="button"
        aria-label="Close"
        onClick={onClose}
        className="animate-fade absolute inset-0 bg-on-surface/40"
      />
      <div className="animate-sheet relative flex max-h-[92vh] w-full max-w-md flex-col overflow-y-auto rounded-t-card bg-surface-container-lowest md:rounded-card">
        <button
          type="button"
          onClick={onClose}
          aria-label="Close"
          className="mx-auto mt-gutter-sm h-1.5 w-12 shrink-0 rounded-full bg-outline-variant"
        />
        <div className="p-card-pad pt-gutter-md">
          <div className="aspect-square w-full overflow-hidden rounded-button bg-surface-container-low">
            {imageSrc(product.imageUrls[0]) && (
              // eslint-disable-next-line @next/next/no-img-element -- small pre-sized WebP from the catalogue
              <img
                src={imageSrc(product.imageUrls[0])}
                alt={product.name}
                width={800}
                height={800}
                className="h-full w-full object-cover"
              />
            )}
          </div>
          <div className="mt-gutter-lg flex items-start justify-between gap-gutter-md">
            <div className="flex flex-col gap-gutter-xs">
              <h2 className="font-brand text-title">{product.name}</h2>
              <p className="text-small text-on-surface-variant">{product.packSize}</p>
            </div>
            <Price price={product.sellingPricePaise} mrp={product.mrpPaise} large />
          </div>
          {product.description && (
            <p className="mt-gutter-md text-body text-on-surface-variant">{product.description}</p>
          )}
          <p className="mt-gutter-md inline-flex items-center gap-gutter-xs rounded-full bg-sage-tint px-gutter-md py-gutter-xs text-small text-on-sage">
            Fresh stock, delivered same day in Pune
          </p>
          <div className="mt-gutter-xl flex items-center gap-gutter-md">
            <QuantityStepper
              name={product.name}
              quantity={quantity}
              onChange={(q) => setLocal(Math.max(1, q))}
              size="lg"
            />
            <button
              type="button"
              onClick={() => {
                setQuantity(product.id, quantity);
                onClose();
              }}
              className="h-13 flex-1 rounded-button bg-primary px-gutter-lg text-body font-semibold text-on-primary transition-[filter] duration-state-change hover:brightness-95"
            >
              {label} · {formatInr(product.sellingPricePaise)}
              {quantity > 1 && <span className="tabular-nums"> × {quantity}</span>}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
