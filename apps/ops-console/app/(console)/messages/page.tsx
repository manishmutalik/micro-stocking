/**
 * Route `/messages`: the message log of the current city, filtered by `?status=` and `?audience=`.
 *
 * App: Ops console. Rules: NTF-02.
 */
import { currentCity } from "@/features/shared-city";
import { MessagesScreen } from "@/features/messages/MessagesScreen";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

type Status = "QUEUED" | "SENT" | "FAILED" | "SKIPPED";
type Audience = "CUSTOMER" | "BRAND" | "STOCKIST" | "OPS" | "USER";

/** The messages page. */
export default async function MessagesPage({
  searchParams,
}: {
  readonly searchParams: Promise<{ status?: string; audience?: string }>;
}) {
  const { status, audience } = await searchParams;
  const city = await currentCity();
  const api = await backend();
  const log = await api.GET("/api/v1/notifications", {
    params: {
      query: {
        cityId: city?.id,
        status: (status as Status | undefined) || undefined,
        audience: (audience as Audience | undefined) || undefined,
        limit: 150,
      },
    },
    cache: "no-store",
  });
  signInAgainIfUnauthorised(log.response);
  return (
    <MessagesScreen
      log={log.data ?? { last24h: {}, messages: [] }}
      status={status}
      audience={audience}
      timezone={city?.timezone ?? "Asia/Kolkata"}
      loadError={
        log.response.ok
          ? undefined
          : errorMessage((log as { error?: unknown }).error, "Could not load messages.")
      }
    />
  );
}
