"use client";
/**
 * Quantity stepper and add button for the product page. Feature: store. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import { useState } from "react";
import { useCart } from "@/features/cart/CartProvider";
import { QuantityStepper } from "./QuantityStepper";

/** Adds the chosen quantity of one product. */
export function AddToCart({
  skuId,
  name,
  pricePaise,
}: {
  readonly skuId: string;
  readonly name: string;
  readonly pricePaise: number;
}) {
  const { quantityOf, setQuantity } = useCart();
  const inCart = quantityOf(skuId);
  const [quantity, setLocal] = useState(1);
  const [added, setAdded] = useState(false);
  return (
    <div className="flex flex-col gap-gutter-sm">
      <div className="flex items-center gap-gutter-md">
        <QuantityStepper
          name={name}
          quantity={quantity}
          onChange={(q) => setLocal(Math.max(1, q))}
          size="lg"
        />
        <button
          type="button"
          onClick={() => {
            setQuantity(skuId, inCart + quantity);
            setAdded(true);
          }}
          className="h-13 flex-1 rounded-button bg-primary px-gutter-lg text-body font-semibold text-on-primary transition-[filter] duration-state-change hover:brightness-95"
        >
          Add to cart · {formatInr(pricePaise)}
          {quantity > 1 && <span className="tabular-nums"> × {quantity}</span>}
        </button>
      </div>
      {added && inCart > 0 && (
        <p className="text-small text-on-sage" role="status">
          {inCart} in your cart
        </p>
      )}
    </div>
  );
}
