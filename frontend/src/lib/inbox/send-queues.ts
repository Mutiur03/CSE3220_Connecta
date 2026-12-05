import { outboxKey, removeFromOutbox } from "./outbox";
import { sendRealtimeFrame, subscribeRealtime } from "../realtime/realtime-hub";
import { createSendQueue, type SendQueue } from "./send-queue";

const queues = new Map<string, SendQueue>();

export function sendQueueFor(orgId: string): SendQueue {
  const existing = queues.get(orgId);
  if (existing) return existing;
  let leave: (() => void) | undefined;
  const queue: SendQueue = createSendQueue({
    transmit: (frame) => sendRealtimeFrame(orgId, frame),
    forget: (job) =>
      removeFromOutbox(outboxKey(orgId, job.conversationId), [
        job.clientMessageId,
      ]),
    onBusyChange: (busy) => {
      if (busy && !leave) {
        leave = subscribeRealtime(orgId, {
          onEvent: (event) => queue.handle(event),
          onOpen: () => queue.opened(),
        });
      } else if (!busy && leave) {
        leave();
        leave = undefined;
      }
    },
  });
  queues.set(orgId, queue);
  return queue;
}
