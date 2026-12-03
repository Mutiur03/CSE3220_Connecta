import { NextRequest, NextResponse } from "next/server";
import { apiBaseUrl } from "@/lib/api";
import { isUuid } from "@/lib/org-validation";
import { ACCESS_COOKIE } from "@/lib/session-cookies";

type Params = Promise<{ id: string; fileId: string }>;

const BACKEND_FAILURE = 502;

// Headers of the backend's answer the browser needs to play, seek and save the file.
const PASSED_HEADERS = [
  "content-type",
  "content-length",
  "content-range",
  "accept-ranges",
  "content-disposition",
  "cache-control",
  "x-content-type-options",
];

// Streams one of the organization's stored files (customer media, sent attachments) from the
// member-only backend route. An <img> or <video> cannot send the bearer token, so this route reads
// the httpOnly access cookie and forwards it. Range passes through, so a video can seek without
// downloading the whole file; a 206 answer and its Content-Range come back unchanged.
export async function GET(
  request: NextRequest,
  { params }: { params: Params },
) {
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  if (!accessToken) return new NextResponse(null, { status: 401 });

  const { id, fileId } = await params;
  if (!isUuid(id) || !isUuid(fileId))
    return new NextResponse(null, { status: 404 });

  const headers: Record<string, string> = {
    Authorization: `Bearer ${accessToken}`,
  };
  const range = request.headers.get("range");
  if (range) headers.Range = range;

  const upstream = await fetch(
    `${apiBaseUrl()}/api/organizations/${id}/files/${fileId}`,
    {
      headers,
      cache: "no-store",
    },
  );
  if (!upstream.ok) {
    // 4xx answers (401, 404, 416) pass through so the caller sees the real reason. Server errors do not.
    const status = upstream.status >= 500 ? BACKEND_FAILURE : upstream.status;
    return new NextResponse(null, { status });
  }

  const passed = new Headers();
  for (const name of PASSED_HEADERS) {
    const value = upstream.headers.get(name);
    if (value) passed.set(name, value);
  }
  return new NextResponse(upstream.body, {
    status: upstream.status,
    headers: passed,
  });
}
