import { headers } from "next/headers";

export function clientHeadersFrom(incoming: Headers): Record<string, string> {
  const forwarded: Record<string, string> = {};
  const userAgent = incoming.get("user-agent");
  if (userAgent) forwarded["User-Agent"] = userAgent;
  const address = incoming.get("x-forwarded-for");
  if (address) forwarded["X-Forwarded-For"] = address;
  return forwarded;
}

export async function forwardedClientHeaders(): Promise<
  Record<string, string>
> {
  return clientHeadersFrom(await headers());
}
