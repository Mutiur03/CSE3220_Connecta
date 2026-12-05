import { apiBaseUrl } from "./api";

const PROBE_TIMEOUT_MS = 1500;

export async function backendIsUp(): Promise<boolean> {
  try {
    const response = await fetch(`${apiBaseUrl()}/actuator/health`, {
      cache: "no-store",
      signal: AbortSignal.timeout(PROBE_TIMEOUT_MS),
    });
    return response.ok;
  } catch {
    return false;
  }
}
