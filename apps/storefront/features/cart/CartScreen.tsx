"use client";
/**
 * The cart (design S3, top half): lines with steppers, the delivery options as tiles, and a
 * summary. Every amount comes from the backend quote (STF-03); delivery fee notes follow the
 * brand's policy (ORD-03, CAT-04).
 *
 * Feature: cart. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import Link from "next/link";
import { useEffect, useState } from "react";
import type { StorefrontProduct } from "@/lib/backend";
import { imageSrc } from "@/lib/images";
import { QuantityStepper } from "@/features/store/QuantityStepper";
import { quoteCart, type Quote } from "./actions";
import { useCart } from "./CartProvider";

type Option = "SAME_DAY" | "EXPRESS";

interface Props {
  readonly slug: string;
  readonly products: readonly StorefrontProduct[];
  /** Where the main button goes; undefined while checkout isn't available. */
  readonly checkoutHref?: string;
}

/** The cart screen. */
export function CartScreen({ slug, products, checkoutHref }: Props) {
  const { cart, quantityOf, setQuantity, saving, error } = useCart();
  const [option, setOption] = useState<Option>("SAME_DAY");
  const [quote, setQuote] = useState<Quote | undefined>();
  const [quoteError, setQuoteError] = useState<string | undefined>();

  // Re-quote whenever the backend has priced a new version of the cart or the option changes.
  useEffect(() => {
    if (!cart || cart.itemCount === 0) return;
    let current = true;
    void quoteCart(cart.id, option).then((result) => {
      if (!current) return;
      if ("quote" in result) {
        setQuote(result.quote);
        setQuoteError(undefined);
      } else setQuoteError(result.error);
    });
    return () => {
      current = false;
    };
  }, [cart, option]);

  const imageOf = (skuId: string) => imageSrc(products.find((p) => p.id === skuId)?.imageUrls[0]);

  if (!cart || cart.itemCount === 0) {
    return (
      <div className="flex flex-col items-center gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-section text-center">
        <p className="font-brand text-title">Your cart is empty</p>
        <p className="text-body text-on-surface-variant">
          Add something you love and it can reach you today.
        </p>
        <Link
          href={`/${slug}`}
          className="mt-gutter-sm inline-flex h-13 items-center rounded-button bg-primary px-gutter-xl font-semibold text-on-primary"
        >
          Back to the store
        </Link>
      </div>
    );
  }

  const busy = saving || !quote || quote.cart.itemsPaise !== cart.itemsPaise;
  const delivery = quote?.deliveryFeePaise ?? 0;
  const freeFrom = quote?.freeDeliveryFromPaise ?? undefined;

  return (
    <div className="flex flex-col gap-gutter-lg pb-32">
      <section aria-label="Items" className="rounded-card border border-outline bg-surface-container-lowest">
        <ul className="divide-y divide-outline">
          {cart.lines.map((line) => (
            <li key={line.skuId} className="flex items-center gap-gutter-md p-gutter-lg">
              <div className="h-16 w-16 shrink-0 overflow-hidden rounded-sm bg-surface-container-low">
                {imageOf(line.skuId) && (
                  // eslint-disable-next-line @next/next/no-img-element -- small thumbnail
                  <img
                    src={imageOf(line.skuId)}
                    alt=""
                    width={64}
                    height={64}
                    className="h-full w-full object-cover"
                  />
                )}
              </div>
              <div className="flex min-w-0 flex-1 flex-col gap-gutter-xs">
                <p className="font-brand line-clamp-2 text-small font-semibold">{line.name}</p>
                <p className="text-caption text-on-surface-variant">
                  {line.packSize} · <span className="tabular-nums">{formatInr(line.unitPricePaise)}</span>
                </p>
                {!line.available && (
                  <p className="text-caption text-on-rose">No longer sold. Please remove it.</p>
                )}
              </div>
              <div className="flex flex-col items-end gap-gutter-sm">
                <QuantityStepper
                  name={line.name}
                  quantity={quantityOf(line.skuId)}
                  onChange={(q) => setQuantity(line.skuId, q)}
                />
                <span className={`text-small tabular-nums ${saving ? "opacity-60" : ""}`}>
                  {formatInr(line.lineTotalPaise)}
                </span>
              </div>
            </li>
          ))}
        </ul>
        <div className="border-t border-outline px-gutter-lg py-gutter-md">
          <Link href={`/${slug}`} className="text-small font-semibold text-link">
            + Add more items
          </Link>
        </div>
      </section>

      <section
        aria-label="When"
        className="flex flex-col gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-card-pad"
      >
        <h2 className="text-heading">When</h2>
        <div className="grid grid-cols-2 gap-gutter-md" role="radiogroup" aria-label="Delivery option">
          {(quote?.options ?? []).map((o) => {
            const selected = o.option === option;
            return (
              <button
                key={o.option}
                type="button"
                role="radio"
                aria-checked={selected}
                onClick={() => setOption(o.option)}
                className={`flex min-h-24 flex-col items-start justify-between gap-gutter-sm rounded-button border-2 p-gutter-lg text-left transition-colors duration-state-change ${
                  selected ? "border-primary bg-primary-tint" : "border-outline bg-surface-container-lowest"
                }`}
              >
                <span className="text-small font-semibold">{o.label}</span>
                {o.feePaise > 0 ? (
                  <span className="rounded-full bg-butter-tint px-gutter-sm py-gutter-xs text-caption text-on-butter tabular-nums">
                    +{formatInr(o.feePaise)}
                  </span>
                ) : (
                  <span className="rounded-full bg-sage-tint px-gutter-sm py-gutter-xs text-caption text-on-sage">
                    Same day
                  </span>
                )}
              </button>
            );
          })}
          {!quote && (
            <div className="col-span-2 h-24 animate-pulse rounded-button bg-surface-container-low" />
          )}
        </div>
      </section>

      <section
        aria-label="Summary"
        className={`flex flex-col gap-gutter-sm rounded-card border border-outline bg-surface-container-lowest p-card-pad transition-opacity ${busy ? "opacity-70" : ""}`}
      >
        <Row label="Items" value={formatInr(quote?.itemsPaise ?? cart.itemsPaise)} />
        <Row
          label="Delivery"
          value={delivery === 0 && quote ? "Free" : formatInr(delivery)}
          accent={delivery === 0 && !!quote}
        />
        {freeFrom !== undefined && delivery > 0 && (
          <p className="text-caption text-on-surface-variant">
            Free delivery on orders above {formatInr(freeFrom)}
          </p>
        )}
        {(quote?.expressFeePaise ?? 0) > 0 && (
          <Row label="Express" value={formatInr(quote?.expressFeePaise ?? 0)} />
        )}
        <div className="my-gutter-xs border-t border-outline" />
        <Row label="Total" value={quote ? formatInr(quote.totalPaise) : "…"} strong />
      </section>

      {(error ?? quoteError ?? quote?.message) && (
        <p
          role="alert"
          className="rounded-button bg-rose-tint px-gutter-lg py-gutter-md text-small text-on-rose"
        >
          {error ?? quoteError ?? quote?.message}
        </p>
      )}

      <div className="fixed inset-x-0 bottom-0 z-30 border-t border-outline bg-surface-container-lowest/95 shadow-whisper backdrop-blur">
        <div className="mx-auto max-w-xl px-card-pad pt-gutter-md pb-[max(16px,env(safe-area-inset-bottom))]">
          {checkoutHref ? (
            <Link
              href={`${checkoutHref}?option=${option}`}
              aria-disabled={busy}
              className={`flex h-13 w-full items-center justify-center rounded-button bg-primary text-body font-semibold text-on-primary transition-[filter] duration-state-change hover:brightness-95 ${busy ? "pointer-events-none opacity-70" : ""}`}
            >
              Checkout{quote ? ` · ${formatInr(quote.totalPaise)}` : ""}
            </Link>
          ) : (
            <p className="flex h-13 w-full items-center justify-center rounded-button bg-surface-container text-body text-on-surface-variant">
              Checkout opens soon
            </p>
          )}
        </div>
      </div>
    </div>
  );
}

function Row({
  label,
  value,
  strong = false,
  accent = false,
}: {
  readonly label: string;
  readonly value: string;
  readonly strong?: boolean;
  readonly accent?: boolean;
}) {
  return (
    <div className={`flex items-baseline justify-between ${strong ? "text-heading" : "text-body"}`}>
      <span className={strong ? "" : "text-on-surface-variant"}>{label}</span>
      <span className={`tabular-nums ${accent ? "text-on-sage" : ""}`}>{value}</span>
    </div>
  );
}
