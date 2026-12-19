"use client";
/**
 * The store's product grid (design S1): square photo, name, pack size, price and a one-tap "+".
 * Tapping a card opens the product sheet (S2). Only this brand's products are ever shown (STF-01).
 *
 * Feature: store. App: Storefront.
 */
import { useState } from "react";
import type { StorefrontProduct } from "@/lib/backend";
import { imageSrc } from "@/lib/images";
import { useCart } from "@/features/cart/CartProvider";
import { Price } from "./Price";
import { ProductSheet } from "./ProductSheet";
import { QuantityStepper } from "./QuantityStepper";

/** Two columns on phones, three on wider screens. */
export function ProductGrid({ products }: { readonly products: readonly StorefrontProduct[] }) {
  const { quantityOf, setQuantity } = useCart();
  const [open, setOpen] = useState<StorefrontProduct | undefined>();

  return (
    <>
      <ul className="grid grid-cols-2 gap-gutter-md md:grid-cols-3 md:gap-gutter-lg">
        {products.map((product) => (
          <li
            key={product.id}
            className="group flex flex-col overflow-hidden rounded-card border border-outline bg-surface-container-lowest transition-shadow duration-state-change hover:shadow-whisper"
          >
            <button
              type="button"
              onClick={() => setOpen(product)}
              className="flex flex-1 flex-col text-left"
              aria-label={`${product.name}, ${product.packSize}: details`}
            >
              <div className="aspect-square w-full overflow-hidden bg-surface-container-low">
                {imageSrc(product.imageUrls[0]) && (
                  // eslint-disable-next-line @next/next/no-img-element -- small pre-sized WebP from the catalogue
                  <img
                    src={imageSrc(product.imageUrls[0])}
                    alt=""
                    width={400}
                    height={400}
                    loading="lazy"
                    className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
                  />
                )}
              </div>
              <div className="flex flex-col gap-gutter-xs px-gutter-md pt-gutter-md">
                <h3 className="font-brand text-small font-semibold leading-snug text-on-surface md:text-body">
                  {product.name}
                </h3>
                <p className="text-caption text-on-surface-variant">{product.packSize}</p>
              </div>
            </button>
            <div className="flex flex-wrap items-center justify-between gap-gutter-sm p-gutter-md pt-gutter-sm">
              <Price price={product.sellingPricePaise} mrp={product.mrpPaise} />
              <div className="ml-auto">
                <QuantityStepper
                  name={product.name}
                  quantity={quantityOf(product.id)}
                  onChange={(q) => setQuantity(product.id, q)}
                />
              </div>
            </div>
          </li>
        ))}
      </ul>
      {open && <ProductSheet product={open} onClose={() => setOpen(undefined)} />}
    </>
  );
}
