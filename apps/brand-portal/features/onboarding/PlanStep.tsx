/**
 * Step 3 of sign-up (design B2): two side-by-side plan cards, Storefront (lavender tint) and Fulfil
 * (sky tint), with prices from Business settings and one primary button under the choice.
 *
 * Feature: onboarding. App: Brand portal. Rules: PAY-03 (first month free), CAT-05.
 */
"use client";

import { Button } from "@microstock/ui";
import { feeLines, monthlyPrice, planCopy, type Plan } from "./plans";

/** Props for {@link PlanStep}. */
export interface PlanStepProps {
  readonly plans: readonly Plan[];
  readonly selected: Plan["plan"];
  readonly onSelect: (plan: Plan["plan"]) => void;
  readonly onBack: () => void;
  readonly onContinue: () => void;
  readonly submitting: boolean;
  readonly error?: string;
}

/** The plan cards and the submit button. */
export function PlanStep({
  plans,
  selected,
  onSelect,
  onBack,
  onContinue,
  submitting,
  error,
}: PlanStepProps) {
  return (
    <div className="flex flex-col gap-gutter-xl">
      <header className="flex flex-col gap-gutter-xs">
        <h2 className="text-title">Choose your plan</h2>
        <p className="text-body text-on-surface-variant">
          A Storefront brand can move to Fulfil later, from the next billing month, without changing its
          products or stock.
        </p>
      </header>
      <div role="radiogroup" aria-label="Plan" className="grid grid-cols-1 gap-gutter-lg md:grid-cols-2">
        {plans.map((plan) => {
          const copy = planCopy[plan.plan];
          const isSelected = plan.plan === selected;
          return (
            <button
              key={plan.plan}
              type="button"
              role="radio"
              aria-checked={isSelected}
              onClick={() => onSelect(plan.plan)}
              className={`flex flex-col gap-gutter-lg rounded-card border-2 p-desktop-pad text-left ${copy.tint} ${
                isSelected ? "border-on-primary" : "border-transparent"
              }`}
            >
              <span className="flex items-start justify-between gap-gutter-md">
                <span className="flex flex-col gap-gutter-xs">
                  <span className="text-title">{copy.name}</span>
                  <span className="text-small text-on-surface-variant">{copy.tagline}</span>
                </span>
                {isSelected ? (
                  <span className="rounded-full bg-surface-container-lowest px-gutter-md py-gutter-xs text-caption">
                    Selected
                  </span>
                ) : null}
              </span>
              <span className="flex items-baseline gap-gutter-xs">
                <span className="text-display">{monthlyPrice(plan)}</span>
                <span className="text-small text-on-surface-variant">/ month</span>
                {plan.firstMonthFree ? (
                  <span className="ml-gutter-sm rounded-full bg-sage-tint px-gutter-md py-gutter-xs text-caption text-on-sage">
                    First month free
                  </span>
                ) : null}
              </span>
              <ul className="flex flex-col gap-gutter-sm text-small">
                {copy.lines.map((line) => (
                  <li key={line} className="flex gap-gutter-sm">
                    <span aria-hidden className="text-on-sage">
                      ✓
                    </span>
                    {line}
                  </li>
                ))}
              </ul>
              <ul className="flex flex-col gap-gutter-xs border-t border-outline-variant pt-gutter-md text-caption text-on-surface-variant">
                {feeLines(plan).map((line) => (
                  <li key={line}>{line}</li>
                ))}
              </ul>
            </button>
          );
        })}
      </div>
      {error ? (
        <p role="alert" className="text-small text-on-rose">
          {error}
        </p>
      ) : null}
      <div className="flex justify-between gap-gutter-md">
        <Button variant="secondary" onClick={onBack}>
          Back to documents
        </Button>
        <Button onClick={onContinue} disabled={submitting}>
          {submitting ? "Sending…" : `Continue with ${planCopy[selected].name}`}
        </Button>
      </div>
    </div>
  );
}
