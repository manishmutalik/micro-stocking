/**
 * Route `/exceptions`: loads the city's open and recently resolved exceptions and the stockists ops
 * can move orders to, then renders the inbox (design O1).
 *
 * App: Ops console.
 */
import { currentCity } from "@/features/shared-city";
import { ExceptionsScreen } from "@/features/exceptions/ExceptionsScreen";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The exceptions page. */
export default async function ExceptionsPage() {
  const city = await currentCity();
  const api = await backend();
  const [inbox, stockists] = await Promise.all([
    api.GET("/api/v1/exceptions", { params: { query: { cityId: city?.id ?? "" } }, cache: "no-store" }),
    api.GET("/api/v1/dispatch/stockists", {
      params: { query: { cityId: city?.id ?? "" } },
      cache: "no-store",
    }),
  ]);
  signInAgainIfUnauthorised(inbox.response);
  return (
    <ExceptionsScreen
      open={inbox.data?.open ?? []}
      resolved={inbox.data?.resolved ?? []}
      stockists={(stockists.data ?? []).map((s) => ({ id: s.id, name: s.name }))}
      timezone={city?.timezone ?? "Asia/Kolkata"}
      now={Date.now()}
      loadError={
        inbox.response.ok
          ? undefined
          : errorMessage((inbox as { error?: unknown }).error, "Could not load the inbox.")
      }
    />
  );
}
