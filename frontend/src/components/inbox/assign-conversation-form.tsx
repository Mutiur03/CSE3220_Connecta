"use client";

import { useActionState } from "react";
import type { MemberAvailability } from "@/lib/inbox/assignment-api";
import { assignConversation } from "@/lib/inbox/inbox-commands";
import { memberOptionLabel, UNASSIGNED } from "@/lib/inbox/assignment-view";
import type { OrgActionState } from "@/lib/org/org-actions";
import { alertText } from "@/lib/shared/org-form-state";
import { useLiveConversation } from "./live-conversation";
import { Alert } from "../ui/alert";
import { Select } from "../ui/select";

type Props = {
  orgId: string;
  conversationId: string;
  members: MemberAvailability[];
  currentId: string | null;
  idPrefix?: string;
};

export default function AssignConversationForm({
  orgId,
  conversationId,
  members,
  currentId,
  idPrefix = "assignee",
}: Props) {
  const [state, formAction, pending] = useActionState(
    (previous: OrgActionState, formData: FormData) =>
      assignConversation(orgId, conversationId, previous, formData),
    {},
  );
  const live = useLiveConversation();
  const saved = (live ? live.assignee?.membershipId : currentId) ?? UNASSIGNED;
  const alert = alertText(state);
  const error = state.errors?.membershipId;
  const status = pending ? "Saving…" : (state.notice ?? "");

  return (
    <form action={formAction} className="flex flex-col gap-2">
      <label htmlFor={idPrefix} className="sr-only">
        Assignee
      </label>
      <Select
        key={saved}
        id={idPrefix}
        name="membershipId"
        defaultValue={saved}
        onChange={(event) => event.currentTarget.form?.requestSubmit()}
        aria-busy={pending}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? `${idPrefix}-error` : `${idPrefix}-status`}
      >
        <option value={UNASSIGNED}>Unassigned</option>
        {members.map((member) => (
          <option key={member.membershipId} value={member.membershipId}>
            {memberOptionLabel(member)}
          </option>
        ))}
      </Select>
      {error && (
        <p id={`${idPrefix}-error`} className="text-sm text-danger">
          {error}
        </p>
      )}
      {alert && <Alert tone="danger">{alert}</Alert>}
      <p
        id={`${idPrefix}-status`}
        role="status"
        className="min-h-4 text-caption text-secondary"
      >
        {status}
      </p>
    </form>
  );
}
