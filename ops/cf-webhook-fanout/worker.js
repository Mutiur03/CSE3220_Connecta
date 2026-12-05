const RELAY_TIMEOUT_MS = 8000;
const FORWARDED_HEADERS = ["content-type", "x-hub-signature-256", "x-hub-signature"];

async function relay(base, request, body) {
  if (!base) return null;
  const url = new URL(request.url);
  const headers = new Headers({ "ngrok-skip-browser-warning": "1" });
  for (const name of FORWARDED_HEADERS) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  try {
    return await fetch(base + url.pathname + url.search, {
      method: request.method,
      headers,
      body,
      signal: AbortSignal.timeout(RELAY_TIMEOUT_MS),
    });
  } catch {
    return null;
  }
}

export default {
  async fetch(request, env) {
    const body = request.method === "GET" || request.method === "HEAD" ? undefined : await request.arrayBuffer();
    const [prod, dev] = await Promise.all([relay(env.PROD_URL, request, body), relay(env.DEV_URL, request, body)]);
    const accepted = [prod, dev].find((response) => response?.ok);
    return accepted ?? new Response("no backend accepted the webhook", { status: 502 });
  },
};
