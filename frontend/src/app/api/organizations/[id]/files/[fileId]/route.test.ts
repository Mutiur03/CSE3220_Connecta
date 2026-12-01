import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GET } from "./route";

const ORG = "00000000-0000-0000-0000-000000000001";
const FILE = "44444444-4444-4444-4444-444444444444";
const ORIGIN = "http://localhost:3000";

const context = (fileId = FILE) => ({
  params: Promise.resolve({ id: ORG, fileId }),
});

function request(headers: Record<string, string> = {}): NextRequest {
  return new NextRequest(`${ORIGIN}/api/organizations/${ORG}/files/${FILE}`, {
    headers,
  });
}

describe("GET stored file proxy", () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    fetchMock.mockReset();
    vi.stubGlobal("fetch", fetchMock);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("answers 401 without calling the backend when there is no access cookie", async () => {
    const response = await GET(request(), context());

    expect(response.status).toBe(401);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("forwards the access cookie as a bearer token and streams the file with its headers", async () => {
    fetchMock.mockResolvedValue(
      new Response("bytes", {
        status: 200,
        headers: {
          "content-type": "application/pdf",
          "content-length": "5",
          "accept-ranges": "bytes",
          "content-disposition": 'inline; filename="a.pdf"',
          "cache-control": "max-age=300, private",
          "x-content-type-options": "nosniff",
          "set-cookie": "leak=1",
        },
      }),
    );

    const response = await GET(
      request({ cookie: "access_token=abc123" }),
      context(),
    );

    const [url, init] = fetchMock.mock.calls[0];
    expect(String(url)).toContain(`/api/organizations/${ORG}/files/${FILE}`);
    expect(init.headers).toEqual({ Authorization: "Bearer abc123" });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("bytes");
    expect(response.headers.get("content-type")).toBe("application/pdf");
    expect(response.headers.get("content-length")).toBe("5");
    expect(response.headers.get("accept-ranges")).toBe("bytes");
    expect(response.headers.get("content-disposition")).toBe(
      'inline; filename="a.pdf"',
    );
    expect(response.headers.get("cache-control")).toBe("max-age=300, private");
    expect(response.headers.get("x-content-type-options")).toBe("nosniff");
    expect(response.headers.get("set-cookie")).toBeNull();
  });

  it("passes a Range request through and returns the 206 partial answer", async () => {
    fetchMock.mockResolvedValue(
      new Response("tail", {
        status: 206,
        headers: {
          "content-type": "video/mp4",
          "content-range": "bytes 96-99/100",
        },
      }),
    );

    const response = await GET(
      request({ cookie: "access_token=abc", range: "bytes=96-" }),
      context(),
    );

    expect(fetchMock.mock.calls[0][1].headers).toEqual({
      Authorization: "Bearer abc",
      Range: "bytes=96-",
    });
    expect(response.status).toBe(206);
    expect(response.headers.get("content-range")).toBe("bytes 96-99/100");
    expect(await response.text()).toBe("tail");
  });

  it("passes a backend 404 or 416 through and turns a backend 500 into 502", async () => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 404 }));
    expect(
      (await GET(request({ cookie: "access_token=abc" }), context())).status,
    ).toBe(404);

    fetchMock.mockResolvedValueOnce(new Response(null, { status: 416 }));
    expect(
      (await GET(request({ cookie: "access_token=abc" }), context())).status,
    ).toBe(416);

    fetchMock.mockResolvedValueOnce(new Response(null, { status: 500 }));
    expect(
      (await GET(request({ cookie: "access_token=abc" }), context())).status,
    ).toBe(502);
  });

  it("answers 404 for a malformed id without calling the backend", async () => {
    const response = await GET(
      request({ cookie: "access_token=abc" }),
      context("not-a-uuid"),
    );

    expect(response.status).toBe(404);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
