"use client";

import { useState } from "react";
import type { FailureReason, MessageStatus } from "@/lib/inbox-api";
import { copyText } from "@/lib/copy-text";
import { Button } from "./ui/button";
import { CheckIcon } from "./icons";

const FAILURE_COPY: Record<FailureReason, string> = {
  WINDOW_CLOSED: "The reply window was closed",
  SEND_FAILED: "Meta could not deliver this message",
  TOKEN_INVALID: "The channel needs to be reconnected",
  RETRIES_EXHAUSTED: "Meta kept refusing this message",
};
const PENDING_COPY =
  "Meta did not confirm this message. Check before sending again.";

const MARK_LABELS = { SENT: "Sent", DELIVERED: "Delivered", READ: "Read" };

/** Quiet delivery mark under an outbound group: the word, with one check for sent and two for delivered and read. */
export function DeliveryMark({
  status,
}: {
  status: Extract<MessageStatus, keyof typeof MARK_LABELS>;
}) {
  return (
    <span className="inline-flex items-center gap-1 [&_svg]:size-3.5">
      <span aria-hidden="true" className="inline-flex">
        <CheckIcon />
        {status !== "SENT" && (
          <span className="-ml-2 inline-flex">
            <CheckIcon />
          </span>
        )}
      </span>
      {MARK_LABELS[status]}
    </span>
  );
}

/** Copies the unsent text so an agent can paste it into the native app, and says whether that worked. */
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

/** What went wrong with an outbound message that was not confirmed as sent. Nothing is resent automatically. */
export function SendProblem({
  status,
  failureReason,
  text,
}: {
  status: "PENDING" | "FAILED";
  failureReason: FailureReason | null | undefined;
  text: string | null;
}) {
  if (status === "PENDING") {
    return (
      <div className="flex flex-wrap items-center gap-x-2 text-caption text-secondary">
        <span className="font-medium text-primary">Not confirmed</span>
        {PENDING_COPY}
      </div>
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-caption text-secondary">
      <span className="font-medium text-danger">Not sent</span>
      <span>{FAILURE_COPY[failureReason ?? "SEND_FAILED"]}</span>
      {text && <CopyTextButton text={text} />}
    </div>
  );
}
