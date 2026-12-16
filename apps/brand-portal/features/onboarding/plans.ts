/**
 * Plan card content for the plan step (design B2). Prices come from the backend (`GET
 * /api/v1/plans`, which reads Business settings); the lines here only describe what each plan is,
 * using facts from the handover, never invented promises.
 *
 * Feature: onboarding. App: Brand portal. Rules: CAT-04, CAT-05, PAY-03.
 */
import type { components } from "@microstock/api-client";
import { formatInr } from "@microstock/ui";

/** A plan as `GET /api/v1/plans` returns it. */
export type Plan = components["schemas"]["PlanView"];

/** Fixed descriptions per plan. */
export const planCopy = {
  STOREFRONT: {
    name: "Storefront",
    tagline: "For brands without an online store",
    lines: [
      "Your own store page with your logo, colours and a QR code",
      "Same-day delivery from verified home stockists",
      "You choose who pays the delivery fee",
    ],
    tint: "bg-primary-tint",
  },
  FULFIL: {
    name: "Fulfil",
    tagline: "For brands with a Shopify store",
    lines: [
      "Orders from your Shopify store are packed and delivered for you",
      "Same-day delivery from verified home stockists",
      "Your customers stay yours",
    ],
    tint: "bg-sky-tint",
  },
} as const;

/** The fee lines under the price, all from Business settings. */
export function feeLines(plan: Plan): string[] {
  const perOrder = plan.plan === "STOREFRONT" ? "pick fee" : "fulfilment fee";
  return [
    `${plan.commissionBps / 100}% commission + ${formatInr(plan.perOrderFeePaise)} ${perOrder} per order`,
    `Delivery ${formatInr(plan.deliveryFeePerOrderPaise)} per order`,
  ];
}

/** The monthly price, e.g. "₹799". */
export function monthlyPrice(plan: Plan): string {
  return formatInr(plan.monthlyFeePaise);
}
