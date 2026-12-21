/**
 * Every message the network sends, with its text in English, Hindi and Marathi (NTF-03), grouped by
 * message. Admins can edit the text; the values each message can fill in are listed.
 *
 * Feature: messages. App: Ops console. Rules: NTF-01, NTF-03, OPS-02.
 */
import type { components } from "@microstock/api-client";
import { Card } from "@microstock/ui";
import Link from "next/link";
import { audienceLabel, messageName } from "./labels";
import { TemplateEditor } from "./TemplateEditor";

type Template = components["schemas"]["TemplateView"];

/** The templates page. */
export function TemplatesScreen({
  templates,
  loadError,
}: {
  readonly templates: readonly Template[];
  readonly loadError?: string;
}) {
  const keys = [...new Set(templates.map((t) => t.key))];
  return (
    <main className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-xs">
        <Link href="/messages" className="text-small text-primary underline">
          ← Messages
        </Link>
        <h1 className="text-title">Message templates</h1>
        <p className="text-small text-on-surface-variant">
          Customer messages start with the brand&apos;s name; the network appears only in the small print.
          Only admins can change a template, and every change is kept in the audit log.
        </p>
      </header>
      {loadError ? (
        <p role="alert" className="text-small text-on-rose">
          {loadError}
        </p>
      ) : null}
      {keys.map((key) => {
        const rows = templates.filter((t) => t.key === key);
        const audience = rows[0]?.audience ?? "";
        return (
          <Card key={key}>
            <h2 className="text-heading">
              {messageName(key)}{" "}
              <span className="text-small text-on-surface-variant">
                to {audienceLabel[audience] ?? audience}
              </span>
            </h2>
            <ul className="flex flex-col">
              {rows.map((t) => (
                <TemplateEditor key={t.id} template={t} />
              ))}
            </ul>
          </Card>
        );
      })}
    </main>
  );
}
