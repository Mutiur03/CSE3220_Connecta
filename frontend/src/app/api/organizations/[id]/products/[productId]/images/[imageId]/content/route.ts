import { NextRequest, NextResponse } from "next/server";
import { apiBaseUrl } from "@/lib/shared/api";
import { isUuid } from "@/lib/org/org-validation";
import { ACCESS_COOKIE } from "@/lib/auth/session-cookies";

type Params = Promise<{ id: string; productId: string; imageId: string }>;

const BACKEND_FAILURE = 502;
const PRIVATE_CACHE = "private, max-age=3600";

export async function GET(
  request: NextRequest,
  { params }: { params: Params },
) {
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  if (!accessToken) return new NextResponse(null, { status: 401 });

  const { id, productId, imageId } = await params;
  if (![id, productId, imageId].every(isUuid))
    return new NextResponse(null, { status: 404 });

  const upstream = await fetch(
    `${apiBaseUrl()}/api/organizations/${id}/products/${productId}/images/${imageId}/content`,
    { headers: { Authorization: `Bearer ${accessToken}` }, cache: "no-store" },
  );
  if (!upstream.ok) {
    const status = upstream.status >= 500 ? BACKEND_FAILURE : upstream.status;
    return new NextResponse(null, { status });
  }

  return new NextResponse(upstream.body, {
    status: 200,
    headers: {
      "Content-Type":
        upstream.headers.get("content-type") ?? "application/octet-stream",
      "Cache-Control": PRIVATE_CACHE,
      "X-Content-Type-Options": "nosniff",
    },
  });
}
