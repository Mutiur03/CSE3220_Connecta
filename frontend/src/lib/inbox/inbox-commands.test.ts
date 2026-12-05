import { afterEach, describe, expect, it, vi } from "vitest";
import { ATTACHMENT_SIZE_MESSAGE } from "./attachment-rules";
import { uploadAttachment } from "./inbox-commands";
import { CommandError } from "../realtime/realtime-command";

const command = vi.hoisted(() => ({ run: vi.fn() }));
vi.mock("../realtime/realtime-command", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../realtime/realtime-command")>()),
  runCommand: command.run,
}));

const png = () => new File(["x"], "receipt.png", { type: "image/png" });

afterEach(() => {
  vi.unstubAllGlobals();
  command.run.mockReset();
});

describe("uploadAttachment", () => {
  it("asks the socket for a slot, then puts the file straight to the backend", async () => {
    command.run.mockResolvedValue({
      uploadId: "slot-1",
      expiresInSeconds: 300,
    });
    const fetchMock = vi
      .fn()
      .mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    expect(await uploadAttachment("o1", "c1", png())).toEqual({
      uploadId: "slot-1",
    });

    expect(command.run).toHaveBeenCalledWith("o1", "attachments.upload-slot", {
      conversationId: "c1",
    });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toMatch(/\/api\/realtime\/uploads\/slot-1$/);
    expect(init.method).toBe("PUT");
    expect((init.body as FormData).get("file")).toBeInstanceOf(File);
  });

  it("says why when the slot is refused, and puts nothing", async () => {
    command.run.mockRejectedValue(new CommandError("NOT_FOUND", "Not found"));
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const result = await uploadAttachment("o1", "c1", png());

    expect(result.uploadId).toBeUndefined();
    expect(result.message).toBeTruthy();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("names a too-large file and reports a lost connection", async () => {
    command.run.mockResolvedValue({ uploadId: "slot-1" });
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(new Response(null, { status: 413 })),
    );
    expect((await uploadAttachment("o1", "c1", png())).message).toBe(
      ATTACHMENT_SIZE_MESSAGE,
    );

    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("offline")));
    expect((await uploadAttachment("o1", "c1", png())).message).toBe(
      "The file did not upload. Try again.",
    );
  });

  it("refuses a file that breaks the rules before asking for a slot", async () => {
    const exe = new File(["x"], "run.exe", {
      type: "application/x-msdownload",
    });

    expect((await uploadAttachment("o1", "c1", exe)).message).toBeTruthy();
    expect(command.run).not.toHaveBeenCalled();
  });
});
