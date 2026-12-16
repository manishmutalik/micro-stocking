/**
 * The brand sign-up form's fields and checks. The checks mirror the backend's (`BrandFormats`) so
 * mistakes show before submitting; the backend still checks everything (BRP-04: plain-language
 * messages).
 *
 * Feature: onboarding. App: Brand portal.
 */
import { z } from "zod";

/** Step 1: business details. */
export const businessDetailsSchema = z.object({
  displayName: z.string().trim().min(2, "Enter the name customers know you by."),
  legalName: z.string().trim().min(2, "Enter the legal name on your GST registration."),
  slug: z
    .string()
    .trim()
    .regex(
      /^$|^[a-z0-9]+(-[a-z0-9]+)*$/,
      "Use lower-case letters, numbers and dashes, like millet-mornings.",
    ),
  cityId: z.string().min(1, "Choose your city."),
  contactName: z.string().trim().min(2, "Enter a contact name."),
  contactEmail: z.union([z.literal(""), z.email("Enter a valid email, or leave it empty.")]),
  gstin: z
    .string()
    .trim()
    .toUpperCase()
    .regex(
      /^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$/,
      "GSTIN should be 15 characters, like 27ABCDE1234F1Z5.",
    ),
  fssaiLicence: z
    .string()
    .trim()
    .regex(/^[0-9]{14}$/, "FSSAI licence number should be 14 digits."),
  bankAccountName: z.string().trim().min(2, "Enter the name on the bank account."),
  bankIfsc: z
    .string()
    .trim()
    .toUpperCase()
    .regex(/^[A-Z]{4}0[A-Z0-9]{6}$/, "IFSC should be 11 characters, like HDFC0001234."),
  bankAccountNumber: z
    .string()
    .trim()
    .regex(/^[0-9]{9,18}$/, "Bank account number should be 9 to 18 digits."),
});

/** The values of step 1. */
export type BusinessDetails = z.infer<typeof businessDetailsSchema>;

/** The three brand checks (CAT-02) and what to upload for each. */
export const brandDocuments = [
  { check: "GST_REGISTRATION", label: "GST registration certificate" },
  { check: "FSSAI_LICENCE", label: "FSSAI licence" },
  { check: "BANK_ACCOUNT", label: "Cancelled cheque or bank statement" },
] as const;

/** One of the three brand checks. */
export type BrandDocumentCheck = (typeof brandDocuments)[number]["check"];

/** Files the backend accepts for documents. */
export const documentAccept = "image/jpeg,image/png,image/webp,application/pdf";

/** Largest document the backend accepts (its multipart limit). */
export const maxDocumentBytes = 10 * 1024 * 1024;
