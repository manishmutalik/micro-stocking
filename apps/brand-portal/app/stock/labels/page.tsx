/**
 * Route `/stock/labels?notes=<id,id>`: printable QR labels for every carton of the given deliveries.
 *
 * Feature: stock. App: Brand portal. Rules: BRP-01 (the backend returns only this brand's notes).
 */
import Link from "next/link";
import { CartonLabel } from "@/features/stock/CartonLabel";
import { PrintButton } from "@/features/stock/PrintButton";
import { signedInBrand } from "@/features/stock/brand";

export const dynamic = "force-dynamic";

/** The labels page. */
export default async function LabelsPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ notes?: string }>;
}) {
  const { notes = "" } = await searchParams;
  const { api } = await signedInBrand();
  const ids = notes.split(",").filter(Boolean).slice(0, 20);
  const loaded = await Promise.all(
    ids.map((id) => api.GET("/api/v1/inbound-notes/{id}", { params: { path: { id } }, cache: "no-store" })),
  );
  const found = loaded.flatMap((r) => (r.data ? [r.data] : []));
  return (
    <main className="mx-auto flex max-w-4xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-wrap items-center justify-between gap-gutter-md print:hidden">
        <div className="flex flex-col gap-gutter-xs">
          <Link href="/stock" className="text-small text-on-surface-variant underline">
            ← Stock
          </Link>
          <h1 className="text-display">Carton labels</h1>
          <p className="text-body text-on-surface-variant">
            Stick one label on each carton. The stockist scans it when it arrives.
          </p>
        </div>
        <PrintButton />
      </header>
      {found.map((note) => (
        <section key={note.id} className="flex flex-col gap-gutter-md">
          <h2 className="text-heading">
            For {note.stockistName}
            {note.areaName ? `, ${note.areaName}` : ""} · {note.totalUnits} units
          </h2>
          <div className="grid gap-gutter-md md:grid-cols-2 print:grid-cols-2">
            {note.cartons.map((carton) => (
              <CartonLabel
                key={carton.id}
                carton={carton}
                brandName={note.brandName}
                stockistName={note.stockistName}
                areaName={note.areaName}
                of={note.cartons.length}
              />
            ))}
          </div>
        </section>
      ))}
      {found.length === 0 ? <p className="text-body">These deliveries were not found.</p> : null}
    </main>
  );
}
