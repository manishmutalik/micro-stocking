/**
 * Form rules for the stock feature, with plain-language messages (BRP-04). The backend checks the
 * business rules again (INV-02 shelf life, IDN-02 stockists); these only catch typing mistakes early.
 *
 * Feature: stock. App: Brand portal.
 */
import { z } from "zod";

/** One product line to send. */
export const sendStockSchema = z.object({
  skuId: z.uuid("Choose a product."),
  units: z.coerce.number().int("Units must be a whole number.").positive("Enter how many units to send."),
  unitsPerCarton: z.coerce
    .number()
    .int("Units per carton must be a whole number.")
    .positive("Enter how many units go in one carton."),
  batchNumber: z.string().trim().min(1, "Enter the batch number printed on the packs."),
  expiryDate: z.string().regex(/^\d{4}-\d{2}-\d{2}$/, "Enter the expiry date."),
});

/** A return request. */
export const returnSchema = z.object({
  skuId: z.uuid("Choose a product."),
  batchId: z.string().optional(),
  units: z.coerce.number().int().positive("Enter how many units to return."),
  reason: z.string().trim().min(3, "Tell us why you want the stock back."),
});

/** One stockist row of the suggested split (from the backend). */
export interface SplitRow {
  readonly stockistId: string;
  readonly stockistName: string;
  readonly areaName?: string | null;
  readonly currentUnits: number;
  readonly suggestedUnits: number;
}
