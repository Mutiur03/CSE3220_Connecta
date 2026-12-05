"use client";

import { useState } from "react";
import type { FailureReason, MessageStatus } from "@/lib/inbox/inbox-api";
import type { OrgActionState } from "@/lib/org/org-actions";
import { copyText } from "@/lib/shared/copy-text";
import { Button } from "../ui/button";
import { CheckIcon, ClockIcon } from "../shared/icons";
import OrgActionButton from "../shared/org-action-button";

const FAILURE_COPY: Record<FailureReason, string> = {
  WINDOW_CLOSED: "The reply window was closed",
  SEND_FAILED: "Meta could not deliver this message",
  TOKEN_INVALID: "The channel needs to be reconnected",
  RETRIES_EXHAUSTED: "Meta kept refusing this message",
};
const UNCERTAIN_COPY =
  "Meta did not confirm it. Check the app before sending again.";
const RESEND_RISK =
  "The first message may already have been delivered, so the customer could see this text twice. It is sent as a new message and the original stays as it is.";
const RESEND_AGAIN = "The text is sent again as a new message.";

const MARK_LABELS = {
  QUEUED: "Queued",
  SENDING: "Sending",
  SENT: "Sent",
  DELIVERED: "Delivered",
  READ: "Seen",
};

export function statusAnnouncement(
  status: MessageStatus,
  failureReason?: FailureReason | null,
): string | null {
  switch (status) {
    case "SENT":
    case "DELIVERED":
    case "READ":
      return `Message ${MARK_LABELS[status].toLowerCase()}`;
    case "UNCERTAIN":
      return "Message may not have been delivered";
    case "FAILED":
      return `Message not sent. ${FAILURE_COPY[failureReason ?? "SEND_FAILED"]}`;
    default:
      return null;
  }
}

export function DeliveryMark({
  status,
}: {
  status: Extract<MessageStatus, keyof typeof MARK_LABELS>;
}) {
  const waiting = status === "QUEUED" || status === "SENDING";
  return (
    <span className="inline-flex items-center gap-1 [&_svg]:size-3.5">
      <span aria-hidden="true" className="inline-flex">
        {waiting ? <ClockIcon /> : <CheckIcon />}
        {(status === "DELIVERED" || status === "READ") && (
          <span className="-ml-2 inline-flex">
            <CheckIcon />
          </span>
        )}
      </span>
      {MARK_LABELS[status]}
    </span>
  );
}

function CopyTextButton({ text }: { text: string }) {
  const [result, setResult] = useState<"idle" | "copied" | "failed">("idle");
  return (
    <>
      <Button
        size="sm"
        onClick={async () =>
          setResult((await copyText(text)) ? "copied" : "failed")
        }
      >
        Copy text
      </Button>
      <span role="status" className="text-caption text-secondary">
        {result === "copied" && "Copied"}
        {result === "failed" && "Could not copy. Select the text instead."}
      </span>
    </>
  );
}

export type ResendAction = (
  previous: OrgActionState,
  formData: FormData,
) => Promise<OrgActionState>;

export function SendProblem({
  status,
  failureReason,
  text,
  resend,
}: {
  status: "UNCERTAIN" | "FAILED";
  failureReason: FailureReason | null | undefined;
  text: string | null;
  resend?: ResendAction;
}) {
  const uncertain = status === "UNCERTAIN";
  return (
    <div className="flex flex-wrap items-center justify-end gap-x-2 gap-y-1 text-caption text-secondary">
      <span
        className={`font-medium ${uncertain ? "text-primary" : "text-danger"}`}
      >
        {uncertain ? "May not have been delivered" : "Not sent"}
      </span>
      <span>
        {uncertain
          ? UNCERTAIN_COPY
          : FAILURE_COPY[failureReason ?? "SEND_FAILED"]}
      </span>
      {text && <CopyTextButton text={text} />}
      {text && resend && (
        <OrgActionButton
          action={resend}
          label="Resend"
          pendingLabel="Resending…"
          size="sm"
          confirm={`${uncertain ? RESEND_RISK : RESEND_AGAIN} “${text.length > 80 ? `${text.slice(0, 80)}…` : text}”`}
        />
      )}
    </div>
  );
}
