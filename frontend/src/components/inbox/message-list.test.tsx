import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { Attachment, Message } from "@/lib/inbox/inbox-api";
import MessageList from "./message-list";

const msg = (over: Partial<Message>): Message => ({
  id: "m",
  direction: "INBOUND",
  text: "hi",
  sentAt: "2026-06-01T10:00:00Z",
  senderId: null,
  senderName: null,
  attachments: [],
  ...over,
});
const file = (over: Partial<Attachment>): Attachment => ({
  id: "a",
  kind: "IMAGE",
  url: "https://cdn.example/media/1",
  fileName: null,
  contentType: null,
  available: true,
  ...over,
});
const html = (props: Omit<Parameters<typeof MessageList>[0], "now">) =>
  renderToStaticMarkup(<MessageList now={NOW} {...props} />);
const NOW = new Date("2026-06-01T12:00:00Z");

describe("MessageList", () => {
  it("loads stored media and files from the organization's member route", () => {
    const route = "/api/organizations/o1/files/f1";
    const markup = html({
      messages: [
        msg({
          attachments: [
            file({ id: "1", kind: "IMAGE", url: `${route}?1` }),
            file({ id: "2", kind: "VIDEO", url: `${route}?2` }),
            file({ id: "3", kind: "AUDIO", url: `${route}?3` }),
            file({
              id: "4",
              kind: "FILE",
              url: `${route}?4`,
              fileName: "invoice.pdf",
            }),
          ],
        }),
      ],
    });
    for (const n of [1, 2, 3, 4]) {
      expect(markup).toContain(`"${route}?${n}"`);
    }
    expect(markup).not.toContain("/api/files/");
  });

  it("shows the oldest message first although the page is newest first", () => {
    const markup = html({
      messages: [
        msg({ id: "2", text: "second" }),
        msg({ id: "1", text: "first" }),
      ],
    });
    expect(markup.indexOf(">first<")).toBeLessThan(markup.indexOf(">second<"));
  });

  it("names the agent on outbound messages only", () => {
    const markup = html({
      messages: [
        msg({ direction: "OUTBOUND", senderName: "Aavas", text: "on it" }),
        msg({ senderName: "Ana", text: "hello" }),
      ],
    });
    expect(markup).toContain("Aavas");
    expect(markup).not.toContain("Ana");
    expect(markup).toContain("bg-accent");
  });

  it("groups consecutive messages from one sender and shows the time once per group", () => {
    const markup = html({
      messages: [
        msg({
          id: "4",
          direction: "OUTBOUND",
          senderId: "u1",
          senderName: "Aavas",
          text: "yes",
          sentAt: "2026-06-01T10:10:00Z",
        }),
        msg({ id: "3", text: "and blue?", sentAt: "2026-06-01T10:02:00Z" }),
        msg({ id: "2", text: "in M?", sentAt: "2026-06-01T10:01:00Z" }),
        msg({ id: "1", text: "hi", sentAt: "2026-06-01T10:00:00Z" }),
      ],
    });
    expect(markup.match(/<li /g)).toHaveLength(2);
    expect(markup.match(/<time /g)).toHaveLength(2);
    expect(markup.match(/rounded-bl-\[4px\]/g)).toHaveLength(1);
    expect(markup.match(/rounded-br-\[4px\]/g)).toHaveLength(1);
  });

  it("puts a labelled break between days", () => {
    const markup = html({
      messages: [
        msg({ id: "2", text: "today", sentAt: "2026-06-01T10:00:00Z" }),
        msg({ id: "1", text: "before", sentAt: "2026-05-20T10:00:00Z" }),
      ],
    });
    expect(markup.match(/<h3 /g)).toHaveLength(2);
    expect(markup).toContain(">Today</h3>");
    expect(markup.indexOf("before")).toBeLessThan(markup.indexOf("today"));
  });

  it("falls back for a message without text", () => {
    expect(html({ messages: [msg({ text: null })] })).toContain("Attachment");
  });

  it("renders an empty state", () => {
    expect(html({ messages: [] })).toContain(
      "No messages in this conversation",
    );
  });

  it("links to older and newer pages only when given", () => {
    const markup = html({
      messages: [msg({})],
      olderHref: "/t?page=1",
      newerHref: "/t",
    });
    expect(markup).toContain('href="/t?page=1"');
    expect(markup).toContain("Load older messages");
    expect(markup).toContain("Show newer messages");
    expect(html({ messages: [msg({})] })).not.toContain("Load older");
  });

  describe("attachments", () => {
    it("shows a photo lazily inside a link that opens it in a new tab, without the label text", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Photo]",
            senderName: "Nadia",
            attachments: [file({})],
          }),
        ],
      });
      expect(markup).toMatch(
        /<a href="https:\/\/cdn.example\/media\/1" target="_blank" rel="noopener noreferrer"[^>]*><img [^>]*alt="Photo from Nadia"[^>]*loading="lazy"/,
      );
      expect(markup).not.toContain("[Photo]");
      expect(markup).not.toContain("Attachment or unsupported");
    });

    it("uses the file name as alt text when there is one", () => {
      const markup = html({
        messages: [msg({ attachments: [file({ fileName: "receipt.jpg" })] })],
      });
      expect(markup).toContain('alt="receipt.jpg"');
    });

    it("plays video and audio with native controls", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Video]",
            attachments: [
              file({ id: "v", kind: "VIDEO" }),
              file({ id: "s", kind: "AUDIO" }),
            ],
          }),
        ],
      });
      expect(markup).toMatch(/<video [^>]*controls=""[^>]*preload="metadata"/);
      expect(markup).toMatch(/<audio [^>]*controls=""/);
      expect(markup).toContain('aria-label="Voice message from the customer"');
    });

    it("links a file by its name", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Attachment]",
            attachments: [file({ kind: "FILE", fileName: "invoice.pdf" })],
          }),
        ],
      });
      expect(markup).toMatch(
        /<a [^>]*rel="noopener noreferrer"[^>]*>.*invoice\.pdf/,
      );
      expect(markup).not.toContain("[Attachment]");
    });

    it("says media past the copy window is no longer available instead of loading its expired link", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Attachment]",
            attachments: [
              file({ id: "i", kind: "IMAGE", available: false }),
              file({ id: "s", kind: "AUDIO", available: false }),
              file({
                id: "f",
                kind: "FILE",
                fileName: "invoice.pdf",
                available: false,
              }),
            ],
          }),
        ],
      });
      expect(markup.match(/Media no longer available/g)).toHaveLength(3);
      expect(markup).not.toContain("https://cdn.example/media/1");
      expect(markup).not.toContain("[Attachment]");
    });

    it("keeps a shared post link even when it is old", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Shared post]",
            attachments: [
              file({
                kind: "LINK",
                url: "https://www.instagram.com/p/old/",
                available: false,
              }),
            ],
          }),
        ],
      });
      expect(markup).toContain('href="https://www.instagram.com/p/old/"');
      expect(markup).not.toContain("Media no longer available");
    });

    it("shows a shared post as one link card that opens Instagram in a new tab, without the label", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Shared post]",
            attachments: [
              file({
                kind: "LINK",
                url: "https://www.instagram.com/p/C8xYz/",
                fileName: "Shared post",
              }),
            ],
          }),
        ],
      });
      expect(markup).toMatch(
        /<a href="https:\/\/www.instagram.com\/p\/C8xYz\/" target="_blank" rel="noopener noreferrer" aria-label="Shared post on Instagram \(opens in a new tab\)"/,
      );
      expect(markup).toContain(">www.instagram.com<");
      expect(markup).toContain("<svg");
      expect(markup).not.toContain("[Shared post]");
    });

    it("hides the story mention label and falls back to a generic title", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Story mention]",
            attachments: [
              file({
                kind: "LINK",
                url: "https://www.instagram.com/stories/nadia/1/",
              }),
            ],
          }),
        ],
      });
      expect(markup).not.toContain("[Story mention]");
      expect(markup).toContain(
        'aria-label="Instagram post on Instagram (opens in a new tab)"',
      );
    });

    it("keeps real text next to a link card", () => {
      const markup = html({
        messages: [
          msg({
            text: "Do you have this in blue?",
            attachments: [
              file({ kind: "LINK", url: "https://www.instagram.com/p/1/" }),
            ],
          }),
        ],
      });
      expect(markup).toContain("Do you have this in blue?");
    });

    it("shows the title as plain text when the link is not http(s)", () => {
      const markup = html({
        messages: [
          msg({
            text: "[Shared post]",
            attachments: [
              file({
                kind: "LINK",
                url: "javascript:alert(1)",
                fileName: "Shared post",
              }),
            ],
          }),
        ],
      });
      expect(markup).toContain("Shared post");
      expect(markup).not.toContain("<a ");
      expect(markup).not.toContain("javascript:");
    });

    it("keeps a real caption next to the media", () => {
      const markup = html({
        messages: [
          msg({ text: "Is this one in stock?", attachments: [file({})] }),
        ],
      });
      expect(markup).toContain("Is this one in stock?");
    });
  });

  describe("a message with only a stand-in label and no media", () => {
    it("says it cannot be shown and where to open it, instead of showing the bracket label", () => {
      const markup = html({
        messages: [msg({ text: "[Attachment]", attachments: [] })],
        appName: "Instagram",
      });
      expect(markup).toContain("Can’t show this attachment here.");
      expect(markup).toContain("Open it in Instagram.");
      expect(markup).not.toContain("[Attachment]");
      expect(markup).not.toContain("not available");
    });

    it("explains a disappearing photo instead of the generic attachment note", () => {
      const markup = html({
        messages: [msg({ text: "[Disappearing photo]", attachments: [] })],
        appName: "Instagram",
      });
      expect(markup).toContain(
        "Disappearing photo. It isn’t kept or shown here.",
      );
      expect(markup).not.toContain("[Disappearing photo]");
      expect(markup).not.toContain("Can’t show this attachment here");
    });

    it("does the same for the other stand-in labels, and leaves real text alone", () => {
      const labels = html({
        messages: [
          msg({ id: "a", text: "[Photo]", attachments: [] }),
          msg({ id: "b", text: "[Voice message]", attachments: [] }),
        ],
      });
      expect(labels.match(/Can’t show this attachment here/g)).toHaveLength(2);
      expect(labels).toContain("Open it in the app.");
      const real = html({
        messages: [msg({ text: "Hello", attachments: [] })],
      });
      expect(real).toContain("Hello");
      expect(real).not.toContain("Can’t show this attachment here");
    });
  });

  describe("send status", () => {
    const out = (over: Partial<Message>) =>
      msg({
        direction: "OUTBOUND",
        senderId: "a",
        senderName: "Dana",
        ...over,
      });

    it.each([
      ["SENT", "Sent"],
      ["DELIVERED", "Delivered"],
      ["READ", "Seen"],
    ] as const)(
      "marks the last outbound message %s with its word",
      (status, label) => {
        const markup = html({ messages: [out({ status })] });
        expect(markup).toContain(label);
        expect(markup).not.toContain("Not sent");
      },
    );

    it("reads a message without a status as sent", () => {
      expect(html({ messages: [out({})] })).toContain("Sent");
    });

    it("marks a group once when every message has the same status", () => {
      const markup = html({
        messages: [
          out({ id: "2", status: "READ", sentAt: "2026-06-01T10:01:00Z" }),
          out({ id: "1", status: "READ" }),
        ],
      });
      expect(markup.match(/Seen/g)).toHaveLength(1);
    });

    it("marks the end of each run of equal status, then the group footer", () => {
      const at = (minute: number) => `2026-06-01T10:0${minute}:00Z`;
      const markup = html({
        messages: [
          out({ id: "5", status: "QUEUED", sentAt: at(5) }),
          out({ id: "4", status: "QUEUED", sentAt: at(4) }),
          out({ id: "3", status: "SENT", sentAt: at(3) }),
          out({ id: "2", status: "DELIVERED", sentAt: at(2) }),
          out({ id: "1", status: "DELIVERED", sentAt: at(1) }),
        ],
      });
      expect(markup.match(/Delivered/g)).toHaveLength(1);
      expect(markup.match(/Sent</g)).toHaveLength(1);
      expect(markup.match(/Queued/g)).toHaveLength(1);
    });

    it("shows a failed send as not sent, with the reason and Copy text", () => {
      const markup = html({
        messages: [
          out({ status: "FAILED", failureReason: "WINDOW_CLOSED", text: "Hi" }),
        ],
      });
      expect(markup).toContain("Not sent");
      expect(markup).toContain("The reply window was closed");
      expect(markup).toContain("Copy text");
      expect(markup).toContain("border-dashed");
      expect(markup).not.toContain("Delivered");
    });

    it("explains a send Meta refused for another reason", () => {
      const markup = html({
        messages: [out({ status: "FAILED", failureReason: "SEND_FAILED" })],
      });
      expect(markup).toContain("Meta could not deliver this message");
    });

    it("says an uncertain send may not have been delivered, with copy and no resend by default", () => {
      const markup = html({ messages: [out({ status: "UNCERTAIN" })] });
      expect(markup).toContain("May not have been delivered");
      expect(markup).toContain("Check the app before sending again");
      expect(markup).toContain("Copy text");
      expect(markup).toContain("border-line-strong");
      expect(markup).not.toContain("Resend");
    });

    it("offers Resend on failed and uncertain text, not on media or inbound", () => {
      const resend = async () => ({});
      const markup = html({
        resend,
        messages: [
          out({ id: "1", status: "FAILED" }),
          out({ id: "2", status: "UNCERTAIN" }),
          out({ id: "3", status: "FAILED", attachments: [file({})] }),
        ],
      });
      expect(markup.match(/Resending…/g)).toHaveLength(2);
    });

    it("shows a queued and a sending message with their own mark", () => {
      expect(html({ messages: [out({ status: "QUEUED" })] })).toContain(
        "Queued",
      );
      const sending = html({ messages: [out({ status: "SENDING" })] });
      expect(sending).toContain("Sending");
      expect(sending).not.toContain("Sent");
      expect(sending).not.toContain("border-dashed");
    });

    it("labels an outbound message with no sender as sent outside Connecta", () => {
      const markup = html({
        messages: [out({ senderId: null, senderName: null })],
      });
      expect(markup).toContain("Sent outside Connecta");
    });

    it("names the agent and leaves inbound messages without any status", () => {
      const markup = html({
        messages: [out({ id: "2" }), msg({ id: "1", status: "FAILED" })],
      });
      expect(markup).toContain("Dana");
      expect(markup).not.toContain("Sent outside Connecta");
      expect(markup).not.toContain("Not sent");
      expect(markup.match(/Sent/g)).toHaveLength(1);
    });
  });
});
