"use client";
/**
 * Holds the customer's cart for one store. The cart lives on the backend (ORD-01: one brand per
 * cart); this browser only remembers its ID. Quantities change instantly on screen, and the money
 * shown is always the backend's answer (STF-03).
 *
 * Feature: cart. App: Storefront.
 */
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { loadCart, saveCart, type Cart } from "./actions";

interface CartState {
  /** The cart as last priced by the backend, or undefined before anything was added. */
  readonly cart: Cart | undefined;
  /** Quantity on screen for a SKU (updated before the backend answers). */
  readonly quantityOf: (skuId: string) => number;
  /** Sets the quantity of a SKU; zero removes it. */
  readonly setQuantity: (skuId: string, quantity: number) => void;
  /** True while a change is being saved. */
  readonly saving: boolean;
  /** The last error, in one plain line. */
  readonly error: string | undefined;
  /** Forgets the cart (after the order is placed). */
  readonly clear: () => void;
}

const CartContext = createContext<CartState | undefined>(undefined);

const storageKey = (slug: string) => `cart:${slug}`;

/** Provides the cart of the store [slug] to the page. */
export function CartProvider({ slug, children }: { readonly slug: string; readonly children: ReactNode }) {
  const [cart, setCart] = useState<Cart | undefined>();
  const [pending, setPending] = useState<Record<string, number>>({});
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | undefined>();
  const cartId = useRef<string | undefined>(undefined);
  const queue = useRef<Promise<void>>(Promise.resolve());
  const wanted = useRef<Map<string, number>>(new Map());

  // Restore the cart this browser started earlier, if it is still open.
  useEffect(() => {
    const id = window.localStorage.getItem(storageKey(slug));
    if (!id) return;
    cartId.current = id;
    void loadCart(id).then((result) => {
      if ("cart" in result) {
        setCart(result.cart);
        wanted.current = new Map(result.cart.lines.map((l) => [l.skuId, l.quantity]));
      } else if (result.gone) {
        window.localStorage.removeItem(storageKey(slug));
        cartId.current = undefined;
      }
    });
  }, [slug]);

  const setQuantity = useCallback(
    (skuId: string, quantity: number) => {
      const next = Math.max(0, quantity);
      if (next === 0) wanted.current.delete(skuId);
      else wanted.current.set(skuId, next);
      setPending((p) => ({ ...p, [skuId]: next }));
      setError(undefined);
      // Saves run one after another so the backend always ends with the latest quantities.
      queue.current = queue.current.then(async () => {
        setSaving(true);
        const lines = [...wanted.current].map(([id, q]) => ({ skuId: id, quantity: q }));
        let result = await saveCart(slug, cartId.current, lines);
        if ("error" in result && result.gone && cartId.current) {
          // The old cart was checked out or removed: start a fresh one with the same lines.
          cartId.current = undefined;
          result = await saveCart(slug, undefined, lines);
        }
        if ("cart" in result) {
          cartId.current = result.cart.id;
          window.localStorage.setItem(storageKey(slug), result.cart.id);
          setCart(result.cart);
          setPending((p) =>
            p[skuId] === next ? Object.fromEntries(Object.entries(p).filter(([id]) => id !== skuId)) : p,
          );
        } else {
          setError(result.error);
          setPending({});
        }
        setSaving(false);
      });
    },
    [slug],
  );

  const clear = useCallback(() => {
    window.localStorage.removeItem(storageKey(slug));
    cartId.current = undefined;
    wanted.current = new Map();
    setCart(undefined);
    setPending({});
  }, [slug]);

  const value = useMemo<CartState>(
    () => ({
      cart,
      quantityOf: (skuId) => pending[skuId] ?? cart?.lines.find((l) => l.skuId === skuId)?.quantity ?? 0,
      setQuantity,
      saving,
      error,
      clear,
    }),
    [cart, pending, setQuantity, saving, error, clear],
  );
  return <CartContext.Provider value={value}>{children}</CartContext.Provider>;
}

/** The current store's cart. Must be used inside {@link CartProvider}. */
export function useCart(): CartState {
  const state = useContext(CartContext);
  if (!state) throw new Error("useCart must be used inside CartProvider");
  return state;
}
