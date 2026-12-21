/**
 * Route `/messages/templates`: every message template, editable by admins.
 *
 * App: Ops console. Rules: NTF-01, NTF-03, OPS-02.
 */
import { TemplatesScreen } from "@/features/messages/TemplatesScreen";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The templates page. */
export default async function TemplatesPage() {
  const api = await backend();
  const templates = await api.GET("/api/v1/notifications/templates", { cache: "no-store" });
  signInAgainIfUnauthorised(templates.response);
  return (
    <TemplatesScreen
      templates={templates.data ?? []}
      loadError={
        templates.response.ok
          ? undefined
          : errorMessage((templates as { error?: unknown }).error, "Could not load templates.")
      }
    />
  );
}
