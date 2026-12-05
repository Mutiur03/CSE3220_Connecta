import { NextRequest, NextResponse } from "next/server";
import { apiBaseUrl } from "@/lib/shared/api";
import { isUuid } from "@/lib/org/org-validation";
import { ACCESS_COOKIE } from "@/lib/auth/session-cookies";

type Params = Promise<{ id: string; fileId: string }>;

const BACKEND_FAILURE = 502;

const PASSED_HEADERS = [
  "content-type",
  "content-length",
  "content-range",
  "accept-ranges",
  "content-disposition",
  "cache-control",
  "x-content-type-options",
];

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
