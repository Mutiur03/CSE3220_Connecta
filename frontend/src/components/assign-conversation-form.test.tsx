// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import type { MemberAvailability } from "@/lib/assignment-api";
import type { OrgActionState } from "@/lib/org-actions";
import AssignConversationForm from "./assign-conversation-form";

const member = (id: string, name: string): MemberAvailability => ({
  membershipId: id,
  userId: `u-${id}`,
  email: `${id}@acme.test`,
  name,
  role: "AGENT",
  assignable: true,
  online: false,
  openConversations: 0,
});

const members = [member("m1", "Mira Das"), member("m2", "Noor Ali")];

type Action = (
  previous: OrgActionState,
  formData: FormData,
) => Promise<OrgActionState>;

// The socket command behind the form, replaced by each test's action.
const commands = vi.hoisted(() => ({ assign: null as null | Action }));
vi.mock("@/lib/inbox-commands", () => ({
  assignConversation: (
    _org: string,
    _conversation: string,
    previous: OrgActionState,
    formData: FormData,
  ) => commands.assign!(previous, formData),
}));

let container: HTMLDivElement;
let root: Root;

beforeAll(() => {
  (
    globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
  ).IS_REACT_ACT_ENVIRONMENT = true;
});

afterEach(() => {
  act(() => root.unmount());
  container.remove();
});

const render = (action: Action, currentId: string | null) => {
  commands.assign = action;
  return act(async () =>
    root.render(
      <AssignConversationForm
        orgId="o"
        conversationId="c"
        members={members}
        currentId={currentId}
      />,
    ),
  );
};

const mount = async (action: Action, currentId: string | null) => {
  container = document.createElement("div");
  document.body.append(container);
  root = createRoot(container);
  await render(action, currentId);
};

const select = () => container.querySelector<HTMLSelectElement>("#assignee")!;
const pick = (value: string) =>
  act(async () => {
    select().value = value;
    select().dispatchEvent(new Event("change", { bubbles: true }));
  });

describe("AssignConversationForm", () => {
  it("derives every id from idPrefix", async () => {
    container = document.createElement("div");
    document.body.append(container);
    root = createRoot(container);
    await act(async () =>
      root.render(
        <AssignConversationForm
          orgId="o"
          conversationId="c"
          members={members}
          currentId={null}
          idPrefix="assignee-compact"
        />,
      ),
    );
    expect(container.querySelector("#assignee-compact")).not.toBeNull();
    expect(container.querySelector("#assignee-compact-status")).not.toBeNull();
    expect(container.querySelector("#assignee")).toBeNull();
    expect(container.querySelector("label")?.htmlFor).toBe("assignee-compact");
  });

  it("starts on the saved assignee and has no save button", async () => {
    await mount(async () => ({}), "m2");
    expect(select().value).toBe("m2");
    expect(container.querySelector("button")).toBeNull();
  });

  it("saves as soon as a member is picked and keeps showing them after the refresh", async () => {
    const action = vi.fn<Action>(async () => ({ notice: "Assignee saved." }));
    await mount(action, null);

    await pick("m1");
    expect(action).toHaveBeenCalledOnce();
    expect(action.mock.calls[0][1].get("membershipId")).toBe("m1");
    expect(container.textContent).toContain("Assignee saved.");

    // The server refresh hands the form its new saved assignee.
    await render(action, "m1");
    expect(select().value).toBe("m1");
  });

  it("saves an empty id to unassign", async () => {
    const action = vi.fn<Action>(async () => ({ notice: "Unassigned." }));
    await mount(action, "m1");

    await pick("");
    expect(action.mock.calls[0][1].get("membershipId")).toBe("");
  });

  it("shows the failure and falls back to the saved assignee", async () => {
    const action = vi.fn<Action>(async () => ({
      message: "That member's account is disabled.",
    }));
    await mount(action, "m2");

    await pick("m1");
    expect(container.querySelector('[role="alert"]')?.textContent).toContain(
      "disabled",
    );
    expect(select().value).toBe("m2");
  });
});
