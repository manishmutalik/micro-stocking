"use client";
/**
 * One-page checkout (designs S3 and S4): phone with OTP, address with a map pin, delivery option,
 * the backend's summary, and one button to pay. Serviceability is checked as soon as the pin
 * moves, before payment (STF-02); every amount comes from the backend quote (STF-03).
 *
 * Feature: checkout. App: Storefront.
 */
import { formatInr } from "@microstock/ui";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { quoteCart, type Quote } from "@/features/cart/actions";
import { useCart } from "@/features/cart/CartProvider";
import {
  placeOrder,
  requestOtp,
  savedDetails,
  signOut,
  verifyOtp,
  type Checkout,
  type Saved,
} from "./actions";
import { LocationPicker, type LatLng } from "./LocationPicker";
import { PaymentSheet } from "./PaymentSheet";

type Option = "SAME_DAY" | "EXPRESS";

// A pin in Baner, the pilot area, until the customer moves it or shares their location.
const DEFAULT_PIN: LatLng = { latitude: 18.5622, longitude: 73.7802 };

interface Props {
  readonly slug: string;
  readonly brandName: string;
  readonly initialOption: Option;
}

/** The checkout screen. */
export function CheckoutScreen({ slug, brandName, initialOption }: Props) {
  const router = useRouter();
  const { cart, clear } = useCart();
  const [saved, setSaved] = useState<Saved | undefined>();
  const [checkedSaved, setCheckedSaved] = useState(false);
  const [option, setOption] = useState<Option>(initialOption);
  const [pin, setPin] = useState<LatLng>(DEFAULT_PIN);
  const [flat, setFlat] = useState("");
  const [building, setBuilding] = useState("");
  const [landmark, setLandmark] = useState("");
  const [editingAddress, setEditingAddress] = useState(true);
  const [quote, setQuote] = useState<Quote | undefined>();
  const [placing, setPlacing] = useState(false);
  const [error, setError] = useState<{ message: string; field?: string } | undefined>();
  const [checkout, setCheckout] = useState<Checkout | undefined>();

  const loadSaved = useCallback(async () => {
    const details = await savedDetails(slug);
    setSaved(details);
    setCheckedSaved(true);
    if (details?.address) {
      setPin({ latitude: details.address.latitude, longitude: details.address.longitude });
      setFlat(details.address.flat);
      setBuilding(details.address.building);
      setLandmark(details.address.landmark ?? "");
      setEditingAddress(false);
    }
  }, [slug]);

  useEffect(() => {
    void loadSaved();
  }, [loadSaved]);

  // STF-02: re-check serviceability and price whenever the pin, option or cart changes.
  useEffect(() => {
    if (!cart || cart.itemCount === 0) return;
    let current = true;
    const timer = setTimeout(() => {
      void quoteCart(cart.id, option, pin).then((result) => {
        if (current && "quote" in result) setQuote(result.quote);
      });
    }, 250);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [cart, option, pin]);

  if (checkout) {
    return (
      <PaymentSheet
        brandName={brandName}
        checkout={checkout}
        onPaid={() => {
          clear();
          router.push(`/t/${checkout.trackingToken}`);
        }}
      />
    );
  }

  if (!cart || cart.itemCount === 0) {
    return (
      <div className="flex flex-col items-center gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-section text-center">
        <p className="font-brand text-title">Your cart is empty</p>
        <Link
          href={`/${slug}`}
          className="inline-flex h-13 items-center rounded-button bg-primary px-gutter-xl font-semibold text-on-primary"
        >
          Back to the store
        </Link>
      </div>
    );
  }

  const signedIn = saved !== undefined;
  const addressReady = flat.trim().length > 0 && building.trim().length > 0;
  const serviceable = quote?.serviceable ?? false;
  const canPay = signedIn && addressReady && serviceable && !quote?.message && !placing;

  const pay = async () => {
    setPlacing(true);
    setError(undefined);
    const result = await placeOrder(cart.id, {
      deliveryOption: option,
      latitude: pin.latitude,
      longitude: pin.longitude,
      flat,
      building,
      landmark: landmark || undefined,
    });
    setPlacing(false);
    if ("ok" in result) setCheckout(result.ok);
    else setError({ message: result.error, field: result.field });
  };

  return (
    <div className="flex flex-col gap-gutter-lg pb-32">
      <PhoneCard
        brandName={brandName}
        saved={saved}
        ready={checkedSaved}
        onVerified={loadSaved}
        onSignOut={async () => {
          await signOut();
          setSaved(undefined);
          setEditingAddress(true);
        }}
      />

      <section
        aria-label="Deliver to"
        className="flex flex-col gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-card-pad"
      >
        <div className="flex items-center justify-between">
          <h2 className="text-heading">Deliver to</h2>
          {!editingAddress && (
            <button
              type="button"
              onClick={() => setEditingAddress(true)}
              className="text-small font-semibold text-link"
            >
              Change
            </button>
          )}
        </div>
        {editingAddress ? (
          <>
            <LocationPicker value={pin} onChange={setPin} />
            <Field
              label="Flat or house number"
              value={flat}
              onChange={setFlat}
              placeholder="Flat 1204, Tower B"
              autoComplete="address-line1"
            />
            <Field
              label="Building and street"
              value={building}
              onChange={setBuilding}
              placeholder="Green Meadows, Baner Road"
              autoComplete="address-line2"
            />
            <Field
              label="Landmark (optional)"
              value={landmark}
              onChange={setLandmark}
              placeholder="Near Balewadi High Street"
            />
          </>
        ) : (
          <p className="text-body">{[flat, building, landmark].filter(Boolean).join(", ")}</p>
        )}
        {quote && (
          <p
            className={`inline-flex items-center gap-gutter-xs self-start rounded-full px-gutter-md py-gutter-xs text-small ${serviceable ? "bg-sage-tint text-on-sage" : "bg-rose-tint text-on-rose"}`}
            role="status"
          >
            {serviceable
              ? `We deliver here · ${quote.areaName ?? "Pune"}`
              : "We don't deliver to this pin yet"}
          </p>
        )}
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
                className={`flex min-h-24 flex-col items-start justify-between gap-gutter-sm rounded-button border-2 p-gutter-lg text-left transition-colors duration-state-change ${selected ? "border-primary bg-primary-tint" : "border-outline bg-surface-container-lowest"}`}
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
        className="flex flex-col gap-gutter-sm rounded-card border border-outline bg-surface-container-lowest p-card-pad"
      >
        <div className="flex items-baseline justify-between text-body">
          <span className="text-on-surface-variant">
            {cart.itemCount} {cart.itemCount === 1 ? "item" : "items"}
          </span>
          <span className="tabular-nums">{formatInr(quote?.itemsPaise ?? cart.itemsPaise)}</span>
        </div>
        <div className="flex items-baseline justify-between text-body">
          <span className="text-on-surface-variant">Delivery</span>
          <span className={`tabular-nums ${quote && quote.deliveryFeePaise === 0 ? "text-on-sage" : ""}`}>
            {quote ? (quote.deliveryFeePaise === 0 ? "Free" : formatInr(quote.deliveryFeePaise)) : "…"}
          </span>
        </div>
        {quote?.freeDeliveryFromPaise && quote.deliveryFeePaise > 0 ? (
          <p className="text-caption text-on-surface-variant">
            Free delivery on orders above {formatInr(quote.freeDeliveryFromPaise)}
          </p>
        ) : null}
        {(quote?.expressFeePaise ?? 0) > 0 && (
          <div className="flex items-baseline justify-between text-body">
            <span className="text-on-surface-variant">Express</span>
            <span className="tabular-nums">{formatInr(quote?.expressFeePaise ?? 0)}</span>
          </div>
        )}
        <div className="my-gutter-xs border-t border-outline" />
        <div className="flex items-baseline justify-between text-heading">
          <span>Total</span>
          <span className="tabular-nums">{quote ? formatInr(quote.totalPaise) : "…"}</span>
        </div>
      </section>

      {(error ?? (quote?.message && quote.serviceable ? { message: quote.message } : undefined)) && (
        <p
          role="alert"
          className="rounded-button bg-rose-tint px-gutter-lg py-gutter-md text-small text-on-rose"
        >
          {error?.message ?? quote?.message}
        </p>
      )}

      <div className="fixed inset-x-0 bottom-0 z-30 border-t border-outline bg-surface-container-lowest/95 shadow-whisper backdrop-blur">
        <div className="mx-auto flex max-w-xl flex-col gap-gutter-xs px-card-pad pt-gutter-md pb-[max(16px,env(safe-area-inset-bottom))]">
          <button
            type="button"
            disabled={!canPay}
            onClick={() => void pay()}
            className="flex h-13 w-full items-center justify-center rounded-button bg-primary text-body font-semibold text-on-primary transition-[filter,opacity] duration-state-change hover:brightness-95 disabled:opacity-50"
          >
            {placing ? "Placing your order…" : `Pay ${quote ? formatInr(quote.totalPaise) : ""} with UPI`}
          </button>
          {!signedIn && checkedSaved && (
            <p className="text-center text-caption text-on-surface-variant">
              Verify your phone number to pay
            </p>
          )}
        </div>
      </div>
    </div>
  );
}

function PhoneCard({
  brandName,
  saved,
  ready,
  onVerified,
  onSignOut,
}: {
  readonly brandName: string;
  readonly saved: Saved | undefined;
  readonly ready: boolean;
  readonly onVerified: () => Promise<void>;
  readonly onSignOut: () => Promise<void>;
}) {
  const [phone, setPhone] = useState("");
  const [challenge, setChallenge] = useState<string | undefined>();
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | undefined>();
  const codeInput = useRef<HTMLInputElement>(null);

  const send = async () => {
    setBusy(true);
    setError(undefined);
    const result = await requestOtp(phone);
    setBusy(false);
    if ("error" in result) return setError(result.error);
    setChallenge(result.ok.challengeId);
    setTimeout(() => codeInput.current?.focus(), 50);
    // Demo only: the backend echoes the code, so it "arrives" like an SMS autofill.
    if (result.ok.devCode) {
      const devCode = result.ok.devCode;
      setTimeout(() => setCode(devCode), 700);
    }
  };

  const verify = useCallback(
    async (value: string) => {
      if (!challenge) return;
      setBusy(true);
      setError(undefined);
      const result = await verifyOtp(challenge, value);
      if ("error" in result) {
        setBusy(false);
        return setError(result.error);
      }
      await onVerified();
      setBusy(false);
    },
    [challenge, onVerified],
  );

  // Auto-advance once six digits are in (design system motion: auto-advance after OTPs).
  useEffect(() => {
    if (code.length === 6 && challenge) void verify(code);
  }, [code, challenge, verify]);

  if (saved) {
    return (
      <section
        aria-label="Your phone"
        className="flex items-center justify-between gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-card-pad"
      >
        <div className="flex flex-col">
          <span className="text-caption text-on-surface-variant">Phone</span>
          <span className="text-body tabular-nums">+91 ••••• •{saved.phoneLast4}</span>
        </div>
        <div className="flex items-center gap-gutter-md">
          <span className="rounded-full bg-sage-tint px-gutter-sm py-gutter-xs text-caption text-on-sage">
            Verified
          </span>
          <button
            type="button"
            onClick={() => void onSignOut()}
            className="text-small text-on-surface-variant underline"
          >
            Not you?
          </button>
        </div>
      </section>
    );
  }

  return (
    <section
      aria-label="Your phone"
      className="flex flex-col gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-card-pad"
    >
      <h2 className="text-heading">Your phone</h2>
      {!ready ? (
        <div className="h-13 animate-pulse rounded-button bg-surface-container-low" />
      ) : (
        <>
          <div className="flex gap-gutter-sm">
            <label className="flex h-13 flex-1 items-center gap-gutter-sm rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-lg focus-within:border-primary">
              <span className="text-body text-on-surface-variant">+91</span>
              <input
                type="tel"
                inputMode="numeric"
                autoComplete="tel-national"
                aria-label="Mobile number"
                placeholder="98765 43210"
                value={phone}
                onChange={(e) => setPhone(e.target.value.replace(/[^\d ]/g, ""))}
                className="w-full bg-transparent text-body tabular-nums outline-none"
              />
            </label>
            <button
              type="button"
              disabled={busy || phone.replace(/\D/g, "").length < 10}
              onClick={() => void send()}
              className="h-13 rounded-button border border-outline bg-surface-container-lowest px-gutter-lg text-small font-semibold disabled:opacity-50"
            >
              {challenge ? "Resend" : "Send OTP"}
            </button>
          </div>
          {challenge && (
            <label className="flex flex-col gap-gutter-xs">
              <span className="text-small text-on-surface-variant">Code from the SMS</span>
              <input
                ref={codeInput}
                inputMode="numeric"
                autoComplete="one-time-code"
                maxLength={6}
                value={code}
                onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
                className="h-13 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-lg text-title tracking-[0.5em] tabular-nums outline-none focus:border-primary"
              />
            </label>
          )}
          {busy && challenge && <p className="text-small text-on-surface-variant">Checking…</p>}
          {error && <p className="text-small text-on-rose">{error}</p>}
          <p className="text-caption text-on-surface-variant">
            We only use your number for delivery updates from {brandName}.
          </p>
        </>
      )}
    </section>
  );
}

function Field({
  label,
  value,
  onChange,
  placeholder,
  autoComplete,
}: {
  readonly label: string;
  readonly value: string;
  readonly onChange: (value: string) => void;
  readonly placeholder?: string;
  readonly autoComplete?: string;
}) {
  return (
    <label className="flex flex-col gap-gutter-xs">
      <span className="text-small text-on-surface-variant">{label}</span>
      <input
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        autoComplete={autoComplete}
        className="h-13 rounded-button border border-outline-variant bg-surface-container-lowest px-gutter-lg text-body outline-none placeholder:text-on-surface-variant/60 focus:border-primary"
      />
    </label>
  );
}
