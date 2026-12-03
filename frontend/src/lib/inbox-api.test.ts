import { afterEach, describe, expect, it, vi } from "vitest";
import {
  countUnassigned,
  fileUrl,
  getConversation,
  listConversations,
  updateReadState,
  listMessages,
  sendAttachment,
  sendMessage,
  updateConversationStatus,
} from "./inbox-api";

function respond(body: unknown) {
  const fetchMock = vi.fn().mockResolvedValue(
    new Response(JSON.stringify(body), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    }),
  );
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

afterEach(() => vi.unstubAllGlobals());

describe("conversation thread api", () => {
  it("gets one conversation, bearer authenticated", async () => {
    const fetchMock = respond({ id: "c1" });
    await getConversation("tok", "o1", "c1");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(/\/api\/organizations\/o1\/conversations\/c1$/);
    expect(init.method).toBe("GET");
    expect(init.headers.Authorization).toBe("Bearer tok");
  });

  it("asks for a page of messages with page and size", async () => {
    const fetchMock = respond({ content: [] });
    await listMessages("tok", "o1", "c1", 2, 30);
    expect(fetchMock.mock.calls[0][0]).toMatch(
      /\/conversations\/c1\/messages\?page=2&size=30$/,
    );
  });

  it("patches the status as JSON", async () => {
    const fetchMock = respond({ id: "c1" });
    await updateConversationStatus("tok", "o1", "c1", "CLOSED");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(/\/conversations\/c1$/);
    expect(init.method).toBe("PATCH");
    expect(JSON.parse(init.body)).toEqual({ status: "CLOSED" });
  });
});

describe("sendMessage", () => {
  it("posts the text to the conversation's messages, bearer authenticated", async () => {
    const fetchMock = respond({ id: "m1" });
    await sendMessage("tok", "o1", "c1", "hello");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(
      /\/api\/organizations\/o1\/conversations\/c1\/messages$/,
    );
    expect(init.method).toBe("POST");
    expect(JSON.parse(init.body)).toEqual({ text: "hello" });
    expect(init.headers.Authorization).toBe("Bearer tok");
  });
});

describe("conversation list and read state api", () => {
  it("asks for open conversations by default and none for the All tab", async () => {
    // A fresh body per call: a Response can be read once.
    const fetchMock = vi.fn().mockImplementation(
      async () =>
        new Response(JSON.stringify({ content: [] }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    );
    vi.stubGlobal("fetch", fetchMock);
    await listConversations("tok", "o1", { q: "ana" }, 0, 20);
    expect(fetchMock.mock.calls[0][0]).toMatch(/\?q=ana&size=20&status=OPEN$/);
    await listConversations("tok", "o1", { tab: "ALL" }, 1, 20);
    expect(fetchMock.mock.calls[1][0]).toMatch(/\?page=1&size=20$/);
    await listConversations("tok", "o1", { tab: "CLOSED" }, 0, 20);
    expect(fetchMock.mock.calls[2][0]).toMatch(/status=CLOSED$/);
  });

  it("puts the read state as JSON", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);
    await updateReadState("tok", "o1", "c1", false);
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(/\/conversations\/c1\/read-state$/);
    expect(init.method).toBe("PUT");
    expect(JSON.parse(init.body)).toEqual({ unread: false });
  });
});

describe("listMessages attachments", () => {
  it("reads a message without attachments from an older backend as none", async () => {
    respond({ content: [{ id: "m1", text: "hi" }], page: 0, size: 30 });
    const page = await listMessages("tok", "o1", "c1", 0, 30);
    expect(page.content[0].attachments).toEqual([]);
  });
});

describe("sendAttachment", () => {
  it("posts the file as multipart without setting Content-Type", async () => {
    const fetchMock = respond({ id: "m1" });
    const file = new File(["x"], "receipt.png", { type: "image/png" });
    const message = await sendAttachment("tok", "o1", "c1", file);
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(
      /\/api\/organizations\/o1\/conversations\/c1\/messages\/attachments$/,
    );
    expect(init.method).toBe("POST");
    expect(init.headers["Content-Type"]).toBeUndefined();
    expect(init.headers.Authorization).toBe("Bearer tok");
    expect((init.body as FormData).get("file")).toBeInstanceOf(File);
    expect(message.attachments).toEqual([]);
  });
});

describe("attachment urls", () => {
  const FILE = "11111111-2222-3333-4444-555555555555";

  const page = (attachments: unknown[]) => ({
    content: [
      {
        id: "m1",
        direction: "INBOUND",
        text: "[Photo]",
        sentAt: "2026-11-25T10:00:00Z",
        senderId: null,
        senderName: null,
        attachments,
      },
    ],
    page: 0,
    size: 20,
    totalElements: 1,
  });

  it("builds the same-origin member route for a stored file", () => {
    expect(fileUrl("org 1", FILE)).toBe(
      `/api/organizations/org%201/files/${FILE}`,
    );
  });

  it("loads a file we hold through the member route of the organization, never a public link", async () => {
    respond(
      page([
        {
          id: "a1",
          kind: "IMAGE",
          url: null,
          fileId: FILE,
          fileName: null,
          contentType: "image/png",
        },
      ]),
    );
    const result = await listMessages("token", "org", "conv", 0, 20);
    expect(result.content[0].attachments[0].url).toBe(
      `/api/organizations/org/files/${FILE}`,
    );
    expect(result.content[0].attachments[0]).not.toHaveProperty("fileId");
  });

  it("passes the backend's availability and reads a missing one as available", async () => {
    respond(
      page([
        {
          id: "a1",
          kind: "IMAGE",
          url: "https://x.fbcdn.net/a.jpg",
          available: false,
        },
        { id: "a2", kind: "IMAGE", url: "https://x.fbcdn.net/b.jpg" },
      ]),
    );
    const result = await listMessages("token", "org", "conv", 0, 20);
    expect(result.content[0].attachments.map((a) => a.available)).toEqual([
      false,
      true,
    ]);
  });

  it("keeps Meta links and shared Instagram posts as they are", async () => {
    const meta = "https://scontent.xx.fbcdn.net/v/t1/photo.jpg?sig=abc";
    const post = "https://www.instagram.com/p/C8xYz/";
    respond(
      page([
        {
          id: "a1",
          kind: "IMAGE",
          url: meta,
          fileId: null,
          fileName: null,
          contentType: null,
        },
        {
          id: "a2",
          kind: "LINK",
          url: post,
          fileName: "Shared post",
          contentType: null,
        },
      ]),
    );
    const result = await listMessages("token", "org", "conv", 0, 20);
    expect(result.content[0].attachments.map((a) => a.url)).toEqual([
      meta,
      post,
    ]);
  });

  it("maps the attachment of a sent file to the member route too", async () => {
    respond({
      ...page([]).content[0],
      attachments: [
        {
          id: "a1",
          kind: "IMAGE",
          url: null,
          fileId: FILE,
          fileName: "cat.png",
          contentType: "image/png",
        },
      ],
    });
    const sent = await sendAttachment(
      "tok",
      "org",
      "conv",
      new File(["x"], "cat.png"),
    );
    expect(sent.attachments[0].url).toBe(
      `/api/organizations/org/files/${FILE}`,
    );
  });

  it("sends the assignee filter, reads a missing assignee as null and counts unassigned", async () => {
    const fetchMock = vi.fn().mockImplementation(
      async () =>
        new Response(
          JSON.stringify({
            content: [{ id: "c1" }],
            page: 0,
            size: 1,
            totalElements: 7,
          }),
          { headers: { "Content-Type": "application/json" } },
        ),
    );
    vi.stubGlobal("fetch", fetchMock);
    const page = await listConversations(
      "tok",
      "o1",
      { assignee: "me" },
      0,
      20,
    );
    expect(fetchMock.mock.calls[0][0]).toMatch(
      /\?assignee=me&size=20&status=OPEN$/,
    );
    expect(page.content[0].assignee).toBeNull();
    await expect(countUnassigned("tok", "o1", { q: "ana" })).resolves.toBe(7);
    expect(fetchMock.mock.calls[1][0]).toMatch(
      /\?q=ana&assignee=none&size=1&status=OPEN$/,
    );
  });
});
