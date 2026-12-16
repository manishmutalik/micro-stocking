/**
 * The brand sign-up wizard (design B2): a 3-step progress line, Business details → Documents →
 * Plan. Answers are saved in the browser as the brand types (except the bank account number), so
 * leaving and coming back keeps them. Everything is sent in one submit at the end.
 *
 * Feature: onboarding. App: Brand portal. Rules: CAT-02, BRP-04.
 */
"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Card } from "@microstock/ui";
import { useEffect, useState, useTransition } from "react";
import { useForm, type FieldPath } from "react-hook-form";
import { submitSignUp } from "./actions";
import { DocumentsStep } from "./DocumentsStep";
import { PlanStep } from "./PlanStep";
import type { Plan } from "./plans";
import { businessDetailsSchema, type BrandDocumentCheck, type BusinessDetails } from "./schema";

/** A city the brand can choose. */
export interface CityOption {
  readonly id: string;
  readonly name: string;
}

const steps = ["Business details", "Documents", "Plan"] as const;
/** Browser storage key of the saved answers; the status page clears it after sign-up. */
export const DRAFT_KEY = "brand-sign-up-draft";

const fields: readonly { name: FieldPath<BusinessDetails>; label: string; hint?: string; type?: string }[] = [
  { name: "displayName", label: "Brand name", hint: "The name customers know you by" },
  { name: "legalName", label: "Legal name", hint: "As on your GST registration" },
  {
    name: "slug",
    label: "Store address (optional)",
    hint: "Letters, numbers and dashes; we make one from your name if empty",
  },
  { name: "contactName", label: "Contact name" },
  { name: "contactEmail", label: "Contact email (optional)", type: "email" },
  { name: "gstin", label: "GSTIN" },
  { name: "fssaiLicence", label: "FSSAI licence number", hint: "14 digits" },
  { name: "bankAccountName", label: "Name on bank account" },
  { name: "bankIfsc", label: "IFSC" },
  {
    name: "bankAccountNumber",
    label: "Bank account number",
    hint: "Stored encrypted; only the last 4 digits are shown later",
  },
];

/** Props for {@link SignUpWizard}. */
export interface SignUpWizardProps {
  readonly plans: readonly Plan[];
  readonly cities: readonly CityOption[];
}

/** The three-step wizard. */
export function SignUpWizard({ plans, cities }: SignUpWizardProps) {
  const [step, setStep] = useState(0);
  const [files, setFiles] = useState<Partial<Record<BrandDocumentCheck, File>>>({});
  const [plan, setPlan] = useState<Plan["plan"]>("STOREFRONT");
  const [submitError, setSubmitError] = useState<string>();
  const [submitting, startSubmit] = useTransition();
  const form = useForm<BusinessDetails>({
    resolver: zodResolver(businessDetailsSchema),
    mode: "onTouched",
    defaultValues: {
      displayName: "",
      legalName: "",
      slug: "",
      cityId: cities[0]?.id ?? "",
      contactName: "",
      contactEmail: "",
      gstin: "",
      fssaiLicence: "",
      bankAccountName: "",
      bankIfsc: "",
      bankAccountNumber: "",
    },
  });

  // Restore and keep saving the draft (never the bank account number).
  useEffect(() => {
    const saved = window.localStorage.getItem(DRAFT_KEY);
    if (saved)
      form.reset({
        ...form.getValues(),
        ...(JSON.parse(saved) as Partial<BusinessDetails>),
        bankAccountNumber: "",
      });
    const subscription = form.watch((values) => {
      window.localStorage.setItem(DRAFT_KEY, JSON.stringify({ ...values, bankAccountNumber: undefined }));
    });
    return () => subscription.unsubscribe();
  }, [form]);

  function submit() {
    setSubmitError(undefined);
    const data = new FormData();
    Object.entries(form.getValues()).forEach(([key, value]) => data.set(key, value));
    data.set("plan", plan);
    Object.entries(files).forEach(([check, file]) => data.set(check, file));
    startSubmit(async () => {
      const result = await submitSignUp(data);
      // Only reached on failure; success redirects to the status page.
      setSubmitError(result.error);
      if (result.field && result.field in form.getValues()) {
        form.setError(result.field as FieldPath<BusinessDetails>, { message: result.error });
        setStep(0);
      }
    });
  }

  return (
    <div className="flex flex-col gap-gutter-xl">
      <ProgressLine current={step} />
      {step === 0 ? (
        <form
          noValidate
          onSubmit={form.handleSubmit(() => setStep(1))}
          className="flex flex-col gap-gutter-xl"
        >
          <Card className="grid grid-cols-1 gap-gutter-lg md:grid-cols-2">
            <label className="flex flex-col gap-gutter-xs text-small">
              City
              <select
                {...form.register("cityId")}
                className="h-12 rounded-sm border border-outline-variant bg-surface-container-lowest px-gutter-md text-body"
              >
                {cities.map((city) => (
                  <option key={city.id} value={city.id}>
                    {city.name}
                  </option>
                ))}
              </select>
            </label>
            {fields.map((field) => {
              const error = form.formState.errors[field.name]?.message;
              const noteId = `${field.name}-note`;
              return (
                <div key={field.name} className="flex flex-col gap-gutter-xs text-small">
                  <label htmlFor={field.name}>{field.label}</label>
                  <input
                    id={field.name}
                    {...form.register(field.name)}
                    type={field.type ?? "text"}
                    aria-invalid={error ? true : undefined}
                    aria-describedby={error || field.hint ? noteId : undefined}
                    className="h-12 rounded-sm border border-outline-variant bg-surface-container-lowest px-gutter-md text-body aria-invalid:border-on-rose"
                  />
                  {error ? (
                    <span id={noteId} role="alert" className="text-caption text-on-rose">
                      {error}
                    </span>
                  ) : field.hint ? (
                    <span id={noteId} className="text-caption text-on-surface-variant">
                      {field.hint}
                    </span>
                  ) : null}
                </div>
              );
            })}
          </Card>
          <div className="flex justify-end">
            <Button type="submit">Continue to documents</Button>
          </div>
        </form>
      ) : null}
      {step === 1 ? (
        <DocumentsStep
          files={files}
          onChange={setFiles}
          onBack={() => setStep(0)}
          onContinue={() => setStep(2)}
        />
      ) : null}
      {step === 2 ? (
        <PlanStep
          plans={plans}
          selected={plan}
          onSelect={setPlan}
          onBack={() => setStep(1)}
          onContinue={submit}
          submitting={submitting}
          error={submitError}
        />
      ) : null}
    </div>
  );
}

function ProgressLine({ current }: { readonly current: number }) {
  return (
    <ol className="flex flex-wrap items-center gap-gutter-md text-small" aria-label="Sign-up steps">
      {steps.map((label, index) => (
        <li
          key={label}
          className="flex items-center gap-gutter-sm"
          aria-current={index === current ? "step" : undefined}
        >
          <span
            className={`flex size-7 items-center justify-center rounded-full text-caption ${
              index < current
                ? "bg-sage-tint text-on-sage"
                : index === current
                  ? "bg-primary text-on-primary"
                  : "bg-surface-container text-on-surface-variant"
            }`}
          >
            {index < current ? "✓" : index + 1}
          </span>
          <span className={index === current ? "font-semibold" : "text-on-surface-variant"}>{label}</span>
          {index < steps.length - 1 ? (
            <span aria-hidden className="text-on-surface-variant">
              →
            </span>
          ) : null}
        </li>
      ))}
    </ol>
  );
}
