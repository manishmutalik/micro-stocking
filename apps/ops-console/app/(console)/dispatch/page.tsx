/**
 * Route `/dispatch?date=YYYY-MM-DD&slot=...`: loads the day's slots, the chosen slot's board (the
 * first slot when none is chosen) and the city's carriers, then renders the board (design O3).
 *
 * App: Ops console.
 */
import { DispatchBoard } from "@/features/dispatch/DispatchBoard";
import { currentCity } from "@/features/shared-city";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The dispatch page. */
export default async function DispatchPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ date?: string; slot?: string }>;
}) {
  const params = await searchParams;
  const city = await currentCity();
  const timezone = city?.timezone ?? "Asia/Kolkata";
  const date = params.date ?? new Date().toLocaleDateString("en-CA", { timeZone: timezone });
  const api = await backend();
  const [slots, carriers] = await Promise.all([
    api.GET("/api/v1/slots", { params: { query: { cityId: city?.id ?? "", date } }, cache: "no-store" }),
    api.GET("/api/v1/carriers", { params: { query: { cityId: city?.id ?? "" } }, cache: "no-store" }),
  ]);
  signInAgainIfUnauthorised(slots.response);
  const slotId = params.slot ?? slots.data?.[0]?.id;
  const board = slotId
    ? await api.GET("/api/v1/slots/{slotId}/trips", { params: { path: { slotId } }, cache: "no-store" })
    : undefined;
  return (
    <DispatchBoard
      date={date}
      slots={slots.data ?? []}
      board={board?.data}
      carriers={(carriers.data ?? [])
        .filter((c) => c.enabled)
        .map((c) => ({ code: c.code, name: c.name, mode: c.mode }))}
      timezone={timezone}
      loadError={
        slots.response.ok
          ? undefined
          : errorMessage((slots as { error?: unknown }).error, "Could not load the slots.")
      }
    />
  );
}
