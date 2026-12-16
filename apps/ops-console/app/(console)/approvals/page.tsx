/**
 * Route `/approvals?tab=stockists|brands&id=...`: loads both queues and the selected application,
 * then renders the approvals screen (design O4).
 *
 * App: Ops console.
 */
import { ApprovalsScreen } from "@/features/approvals/ApprovalsScreen";
import { fromBrand, fromStockist, type ApplicantKind, type Application } from "@/features/approvals/model";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The approvals page. */
export default async function ApprovalsPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ tab?: string; id?: string }>;
}) {
  const params = await searchParams;
  const kind: ApplicantKind = params.tab === "brands" ? "brands" : "stockists";
  const api = await backend();
  const [stockists, brands] = await Promise.all([
    api.GET("/api/v1/stockists/applications", { cache: "no-store" }),
    api.GET("/api/v1/brands", { cache: "no-store" }),
  ]);
  signInAgainIfUnauthorised(stockists.response);
  const queues: Record<ApplicantKind, Application[]> = {
    stockists: (stockists.data ?? []).map(fromStockist),
    brands: (brands.data ?? []).map(fromBrand),
  };
  const queue = queues[kind];
  const loadError = (kind === "stockists" ? stockists.error : brands.error)
    ? errorMessage(kind === "stockists" ? stockists.error : brands.error, "Could not load the queue.")
    : undefined;

  // The selected application may have just been decided and left the queue, so load it by ID.
  const selectedId = params.id ?? queue[0]?.id;
  let selected: Application | undefined;
  if (selectedId) {
    if (kind === "stockists") {
      const { data } = await api.GET("/api/v1/stockists/{id}", {
        params: { path: { id: selectedId } },
        cache: "no-store",
      });
      selected = data ? fromStockist(data) : undefined;
    } else {
      const { data } = await api.GET("/api/v1/brands/{id}", {
        params: { path: { id: selectedId } },
        cache: "no-store",
      });
      selected = data ? fromBrand(data) : undefined;
    }
  }

  return (
    <ApprovalsScreen
      kind={kind}
      queue={queue}
      selected={selected}
      counts={{ stockists: queues.stockists.length, brands: queues.brands.length }}
      loadError={loadError}
    />
  );
}
