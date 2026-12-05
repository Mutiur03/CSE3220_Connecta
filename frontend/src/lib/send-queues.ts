// The tab's send queue of each organization, wired to the live socket and the outbox. One per organization, so
// a reply keeps going when the agent opens another conversation before its answer arrives.
import { outboxKey, removeFromOutbox } from "./outbox";
import { sendRealtimeFrame, subscribeRealtime } from "./realtime-hub";
import { createSendQueue, type SendQueue } from "./send-queue";

const queues = new Map<string, SendQueue>();

/** The organization's queue. It joins the live socket while it has replies to send and leaves when it is empty. */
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
