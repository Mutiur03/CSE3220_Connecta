import type {
  AssignmentRecord,
  MemberAvailability,
} from "@/lib/inbox/assignment-api";
import type { Page } from "@/lib/org/org-api";
import { LocalTime } from "../shared/local-time";
import { historyLine } from "@/lib/inbox/assignment-view";
import AssignConversationForm from "./assign-conversation-form";
import { Alert } from "../ui/alert";

type Props = {
  orgId: string;
  conversationId: string;
  currentId: string | null;
  members: MemberAvailability[] | null;
  history: Page<AssignmentRecord> | null;
};

export default function AssignmentPanel({
  orgId,
  conversationId,
  currentId,
  members,
  history,
}: Props) {
  return (
    <section aria-label="Assignment" className="flex flex-col gap-3 pt-1">
      {members ? (
        <AssignConversationForm
          orgId={orgId}
          conversationId={conversationId}
          members={members}
          currentId={currentId}
        />
      ) : (
        <Alert tone="danger">
          Team members could not be loaded. Refresh the page to try again.
        </Alert>
      )}
      {history ? (
        <details className="text-sm">
          <summary className="min-h-8 cursor-pointer py-1 text-secondary hover:text-primary">
            Assignment history ({history.totalElements})
          </summary>
          {history.content.length === 0 ? (
            <p className="py-2 text-secondary">
              Nobody has held this conversation yet.
            </p>
          ) : (
            <ul className="flex flex-col divide-y divide-line-subtle">
              {history.content.map((record) => (
                <li
                  key={record.id}
                  className="flex flex-wrap justify-between gap-x-4 py-2"
                >
                  <span>{historyLine(record)}</span>
                  <LocalTime
                    iso={record.createdAt}
                    kind="dateTime"
                    className="figure text-caption text-secondary"
                  />
                </li>
              ))}
            </ul>
          )}
        </details>
      ) : (
        <Alert tone="danger">Assignment history could not be loaded.</Alert>
      )}
    </section>
  );
}
