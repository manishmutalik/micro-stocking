/**
 * One message in the log: who it was for, how it went (channel and outcome), the text as sent, and a
 * "Send again" button when it failed. An SMS that replaced a failed WhatsApp message says so (NTF-02).
 *
 * Feature: messages. App: Ops console. Rules: NTF-01, NTF-02, NTF-04.
 */
"use client";

import type { components } from "@microstock/api-client";
import { Button, StatusBadge } from "@microstock/ui";
import { useActionState } from "react";
import { type MessageActionState, retryMessage } from "./actions";
import { audienceLabel, channelLabel, languageLabel, messageName, outcome } from "./labels";

type Message = components["schemas"]["NotificationView"];

/** Props for {@link MessageRow}. */
export interface MessageRowProps {
  readonly message: Message;
  readonly time: string;
}

/** A row of the log. */
export function MessageRow({ message, time }: MessageRowProps) {
  const [state, action, pending] = useActionState<MessageActionState, FormData>(retryMessage, {});
  const result = message.replacedBySms
    ? { status: "near_expiry" as const, label: "Sent by SMS instead" }
    : (outcome[message.status] ?? { status: "placed" as const, label: message.status });
  const who = audienceLabel[message.audience] ?? message.audience;
  return (
    <li className="flex flex-col gap-gutter-xs border-b border-outline-variant py-gutter-md last:border-b-0">
      <div className="flex flex-wrap items-center gap-gutter-sm">
        <span className="w-28 shrink-0 text-caption text-on-surface-variant">{time}</span>
        <span className="text-small font-semibold">{messageName(message.templateKey)}</span>
        <span className="text-small text-on-surface-variant">
          to {who}
          {message.recipient !== who ? ` · ${message.recipient}` : ""} ({message.address})
        </span>
        <span className="ml-auto flex items-center gap-gutter-sm">
          <span className="text-caption text-on-surface-variant">
            {channelLabel[message.channel] ?? message.channel} ·{" "}
            {languageLabel[message.language] ?? message.language}
          </span>
          <StatusBadge status={result.status} label={result.label} />
        </span>
      </div>
      <details className="pl-0 md:pl-[7.5rem]">
        <summary className="cursor-pointer text-small text-on-surface-variant">
          From <span className="text-on-surface">{message.senderName}</span>
          {message.subject ? ` · ${message.subject}` : ""}
          {message.fallbackOf ? " · sent by SMS because WhatsApp failed" : ""}
          {message.lastError && message.status !== "SENT" ? ` · ${message.lastError}` : ""}
        </summary>
        <p className="mt-gutter-xs whitespace-pre-line rounded-sm bg-surface-container-low p-gutter-md text-small">
          {message.text}
        </p>
      </details>
      {message.status === "FAILED" && !message.replacedBySms && message.templateKey !== "otp.user" ? (
        <form action={action} className="flex items-center gap-gutter-sm md:pl-[7.5rem]">
          <input type="hidden" name="id" value={message.id} />
          <Button type="submit" variant="secondary" disabled={pending}>
            Send again
          </Button>
          {state.error ? (
            <span role="alert" className="text-caption text-on-rose">
              {state.error}
            </span>
          ) : null}
        </form>
      ) : null}
    </li>
  );
}
