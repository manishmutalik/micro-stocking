/**
 * Display formatting only. STF-03: the front end never calculates money; it formats amounts the
 * backend has already priced (integer paise, PAY-01).
 *
 * Module: packages/ui.
 */

const PAISE_PER_RUPEE = 100;

/**
 * Formats integer paise in the Indian style: `₹1,25,000`, or `₹59.50` when there are paise.
 *
 * @param paise amount from the API, in paise
 * @throws Error if `paise` is not a whole number
 */
export function formatInr(paise: number): string {
  if (!Number.isInteger(paise)) throw new Error(`Money must be whole paise, got ${paise}`);
  const hasPaise = paise % PAISE_PER_RUPEE !== 0;
  return new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    minimumFractionDigits: hasPaise ? 2 : 0,
    maximumFractionDigits: hasPaise ? 2 : 0,
  }).format(paise / PAISE_PER_RUPEE);
}
