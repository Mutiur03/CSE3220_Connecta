import { sendRealtimeFrame, subscribeRealtime } from "./realtime-hub";

export const COMMAND_TIMEOUT_MS = 10_000;
export const COMMAND_NO_ANSWER =
  "The server did not answer. Check your connection and try again.";
const SIGNED_OUT = "Your session ended. Sign in again.";

export class CommandError extends Error {
  constructor(
    readonly code: string,
    message: string,
  ) {
    super(message);
  }
}

export function runCommand<T>(
  orgId: string,
  name: string,
  args: Record<string, unknown> = {},
  timeoutMs = COMMAND_TIMEOUT_MS,
): Promise<T> {
  const id = crypto.randomUUID();
  const frame = JSON.stringify({ type: "command", id, name, args });
  return new Promise<T>((resolve, reject) => {
    let written = false;
    const write = () => {
      if (!written) written = sendRealtimeFrame(orgId, frame);
    };
    const finish = () => {
      clearTimeout(timer);
      stop();
    };
    const stop = subscribeRealtime(orgId, {
      onOpen: write,
      onEvent: (event) => {
        if (event.id !== id) return;
        if (event.type === "command.result") {
          finish();
          resolve(event.result as T);
        } else if (event.type === "command.error") {
          finish();
          reject(
            new CommandError(
              event.code ?? "UNAVAILABLE",
              event.detail ?? COMMAND_NO_ANSWER,
            ),
          );
        }
      },
      onUnauthorized: () => {
        finish();
        reject(new CommandError("UNAUTHORIZED", SIGNED_OUT));
      },
    });
    const timer = setTimeout(() => {
      stop();
      reject(new CommandError("UNAVAILABLE", COMMAND_NO_ANSWER));
    }, timeoutMs);
    write();
  });
}

export function commandErrorMessage(error: unknown): string {
  return error instanceof CommandError ? error.message : COMMAND_NO_ANSWER;
}
