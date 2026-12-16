/**
 * One shape for stockist and brand applications, so the approvals screen (design O4) shows both
 * with the same queue and review layout.
 *
 * Feature: approvals. App: Ops console. Rules: IDN-02 (five stockist checks), CAT-02 (three brand checks).
 */
import type { components } from "@microstock/api-client";

/** Which queue tab. */
export type ApplicantKind = "stockists" | "brands";

/** Review state of one check, as the backend reports it. */
export type CheckStatus = "MISSING" | "PENDING" | "APPROVED" | "REJECTED";

/** One document check in an application. */
export interface ReviewCheck {
  readonly check: string;
  readonly label: string;
  readonly status: CheckStatus;
  readonly fileName?: string;
  readonly reviewNote?: string;
}

/** An application in the queue or under review. */
export interface Application {
  readonly kind: ApplicantKind;
  readonly id: string;
  readonly name: string;
  /** Area or plan, and when they applied. */
  readonly subtitle: string;
  readonly status: string;
  readonly statusReason?: string;
  readonly approvedChecks: number;
  readonly totalChecks: number;
  /** True when every check is approved, so the application can be activated. */
  readonly canApprove: boolean;
  readonly checks: readonly ReviewCheck[];
  /** Extra facts ops compare the documents against. */
  readonly facts: readonly { readonly label: string; readonly value: string }[];
}

const appliedDate = new Intl.DateTimeFormat("en-IN", {
  day: "numeric",
  month: "short",
  timeZone: "Asia/Kolkata",
});

const languages: Record<string, string> = { en: "English", hi: "Hindi", mr: "Marathi" };

const planNames = { STOREFRONT: "Storefront", FULFIL: "Fulfil" } as const;

/** A stockist application from `GET /api/v1/stockists/...`. */
export function fromStockist(view: components["schemas"]["StockistApplicationView"]): Application {
  return {
    kind: "stockists",
    id: view.id,
    name: view.displayName,
    subtitle: `${view.areaName ?? "Area unknown"} · Applied ${appliedDate.format(new Date(view.appliedAt))}`,
    status: view.status,
    statusReason: view.statusReason ?? undefined,
    approvedChecks: view.approvedChecks,
    totalChecks: view.totalChecks,
    canApprove: view.canApprove,
    checks: view.checks.map((c) => ({
      check: c.check,
      label: c.label,
      status: c.status,
      fileName: c.document?.fileName,
      reviewNote: c.reviewNote ?? undefined,
    })),
    facts: [
      { label: "Phone", value: view.phone },
      { label: "Address", value: view.address },
      { label: "Storage point", value: view.storagePoint ?? "Not given" },
      { label: "Language", value: languages[view.preferredLanguage] ?? view.preferredLanguage },
    ],
  };
}

/** A brand application from `GET /api/v1/brands/...`. */
export function fromBrand(view: components["schemas"]["BrandView"]): Application {
  return {
    kind: "brands",
    id: view.id,
    name: view.displayName,
    subtitle: `${planNames[view.plan]} plan · Applied ${appliedDate.format(new Date(view.submittedAt))}`,
    status: view.status,
    statusReason: view.statusReason ?? undefined,
    approvedChecks: view.approvedChecks,
    totalChecks: view.totalChecks,
    canApprove: view.canApprove,
    checks: view.checks.map((c) => ({
      check: c.check,
      label: c.label,
      status: c.status,
      fileName: c.document?.fileName,
      reviewNote: c.reviewNote ?? undefined,
    })),
    facts: [
      { label: "Legal name", value: view.legalName },
      { label: "GSTIN", value: view.gstin ?? "Not given" },
      { label: "FSSAI licence", value: view.fssaiLicence ?? "Not given" },
      {
        label: "Bank account",
        value: view.bankAccountLast4
          ? `${view.bankAccountName ?? ""} · ${view.bankIfsc ?? ""} · ending ${view.bankAccountLast4}`
          : "Not given",
      },
      {
        label: "Contact",
        value: [view.contactName, view.contactEmail].filter(Boolean).join(" · ") || "Not given",
      },
    ],
  };
}
