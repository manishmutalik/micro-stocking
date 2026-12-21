/**
 * One message template with an edit form. Only admins can save (OPS-02), always with a reason
 * (OPS-01); customer messages must start with {{brandName}} (NTF-01), which the backend checks.
 *
 * Feature: messages. App: Ops console. Rules: NTF-01, NTF-03, OPS-01, OPS-02.
 */
"use client";

import type { components } from "@microstock/api-client";
import { Button } from "@microstock/ui";
import { useActionState, useState } from "react";
import { type MessageActionState, saveTemplate } from "./actions";
import { channelLabel, languageLabel } from "./labels";

type Template = components["schemas"]["TemplateView"];

const field = "rounded-sm border border-outline-variant px-gutter-md py-gutter-sm text-small";

/** A template row. */
export function TemplateEditor({ template }: { readonly template: Template }) {
  const [state, action, pending] = useActionState<MessageActionState, FormData>(saveTemplate, {});
  const [editing, setEditing] = useState(false);
  const channel = template.channel ? channelLabel[template.channel] : "WhatsApp and SMS";
  return (
    <li className="flex flex-col gap-gutter-xs border-b border-outline-variant py-gutter-md last:border-b-0">
      <div className="flex flex-wrap items-center gap-gutter-sm">
        <span className="w-20 text-small font-semibold">
          {languageLabel[template.language] ?? template.language}
        </span>
        <span className="text-caption text-on-surface-variant">{channel}</span>
        {!template.active ? <span className="text-caption text-on-rose">Switched off</span> : null}
        {!editing ? (
          <button
            type="button"
            className="ml-auto text-small text-primary underline"
            onClick={() => setEditing(true)}
          >
            Edit
          </button>
        ) : null}
      </div>
      {!editing ? (
        <p className="whitespace-pre-line text-small">
          {template.subject ? <span className="font-semibold">{template.subject} · </span> : null}
          {template.body}
          {template.smallPrint ? (
            <span className="block text-caption text-on-surface-variant">{template.smallPrint}</span>
          ) : null}
        </p>
      ) : (
        <form action={action} className="flex flex-col gap-gutter-sm">
          <input type="hidden" name="id" value={template.id} />
          {template.channel === "EMAIL" ? (
            <label className="flex flex-col gap-gutter-xs text-caption">
              Subject
              <input name="subject" defaultValue={template.subject ?? ""} className={field} />
            </label>
          ) : null}
          <label className="flex flex-col gap-gutter-xs text-caption">
            Text
            <textarea name="body" defaultValue={template.body} rows={3} className={field} />
          </label>
          <label className="flex flex-col gap-gutter-xs text-caption">
            Small print
            <input name="smallPrint" defaultValue={template.smallPrint ?? ""} className={field} />
          </label>
          <p className="text-caption text-on-surface-variant">
            Values you can use: {template.placeholders.map((p) => `{{${p}}}`).join(" ")}
          </p>
          <label className="flex items-center gap-gutter-sm text-small">
            <input type="checkbox" name="active" defaultChecked={template.active} /> Send this message
          </label>
          <label className="flex flex-col gap-gutter-xs text-caption">
            Reason (kept in the audit log)
            <input name="reason" required className={field} />
          </label>
          <div className="flex items-center gap-gutter-sm">
            <Button type="submit" disabled={pending}>
              Save
            </Button>
            <Button type="button" variant="secondary" onClick={() => setEditing(false)}>
              Cancel
            </Button>
            {state.error ? (
              <span role="alert" className="text-caption text-on-rose">
                {state.error}
              </span>
            ) : null}
            {state.done ? <span className="text-caption text-on-sage">Saved</span> : null}
          </div>
        </form>
      )}
    </li>
  );
}
