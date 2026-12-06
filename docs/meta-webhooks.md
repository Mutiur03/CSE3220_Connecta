# Meta integration: webhooks, messaging and sync

How Connecta talks to Meta for Messenger (Facebook Pages) and Instagram: receiving messages by webhook, sending replies,
importing history, keeping tokens and subscriptions healthy, and removing data when a user leaves.

## Contents

1. [Overview](#1-overview)
2. [Setup](#2-setup)
3. [Receiving: the webhook endpoint](#3-receiving-the-webhook-endpoint)
4. [Processing events](#4-processing-events)
5. [Incoming media](#5-incoming-media)
6. [Customer profile lookup](#6-customer-profile-lookup)
7. [Sending replies: the outbound queue](#7-sending-replies-the-outbound-queue)
8. [Importing past conversations](#8-importing-past-conversations)
9. [Recent-message sync](#9-recent-message-sync)
10. [Graph rate limits](#10-graph-rate-limits)
11. [Token health](#11-token-health)
12. [Disconnect, deauthorize and data deletion](#12-disconnect-deauthorize-and-data-deletion)
13. [Disappearing (view-once) photos](#13-disappearing-view-once-photos)
14. [Security rules for tokens](#14-security-rules-for-tokens)
15. [Metrics and alerts](#15-metrics-and-alerts)
16. [Design patterns used](#16-design-patterns-used)
17. [Known limits and unverified points](#17-known-limits-and-unverified-points)

## 1. Overview

Meta delivers new messages to **one callback URL per Meta app**. Two products use it: Messenger (webhook object `page`) and
Instagram (object `instagram`). The webhook is the fast path; a scheduled sync and a one-time history import are the safety nets.

```
Meta --POST /api/meta/webhooks--> intake (verify signature, store row, answer 200)
                                      |
                                      v   after commit
                        RabbitMQ queue meta.webhook.events (event id only)
                                      |
                                      v
                 consumer: claim row -> parse -> route to organization -> save in inbox
                                      |
                                      +--> MessageReceivedEvent -> assignment, realtime push, media copy, profile lookup

Agent reply --POST .../messages--> row QUEUED --> outbound queue (4 shards) --> Meta Send API
Scheduled jobs: recent-message sync, token refresh, subscription check, sweepers, retention
```

Principles that run through the whole design:

- **PostgreSQL is the source of truth.** The broker only says "event X is waiting"; payloads and message rows stay in the
  database, so losing the broker loses no data and sweepers republish whatever is pending.
- **Everything is idempotent.** A message is recorded once per organization (`meta_processed_messages`, unique Meta message id),
  so redeliveries, retries, the sync and the history import never create duplicates.
- **No database connection is held across a Meta call.** Meta is called outside transactions.
- **Tenant scoping.** Every lookup and write carries the organization; another tenant's id is never touched.
- **No secret in a log, URL or response.** See [section 14](#14-security-rules-for-tokens).

## 2. Setup

### Meta app dashboard (manual, once per app)

| Setting | Value |
|---|---|
| Webhook callback URL (Messenger and Instagram products) | `<APP_BASE_URL>/api/meta/webhooks` (the backend's public URL, `https://<API_DOMAIN>` on the VPS) |
| Verify token | the value of `META_WEBHOOK_VERIFY_TOKEN` |
| Webhook fields | `messages`; for Messenger also `message_deliveries` and `message_reads` (delivery and read receipts) |
| OAuth redirect URI | `<APP_BASE_URL>/api/meta/oauth/callback` |
| Deauthorize callback URL (Facebook and Instagram apps) | `<APP_BASE_URL>/api/meta/deauthorize` |
| Data deletion request URL (Facebook and Instagram apps) | `<APP_BASE_URL>/api/meta/data-deletion` |

Any other callback path (for example `/api/webhooks/meta`) is not public and answers `401`, so Meta would never deliver.
Pages connected before the delivery and read fields were added must be reconnected once to subscribe to them.

To feed production and a developer's machine from the one callback URL Meta allows, use the Cloudflare Worker in
[`ops/cf-webhook-fanout`](../ops/cf-webhook-fanout/README.md) as the callback URL instead.

### Environment variables

| Variable | Purpose |
|---|---|
| `META_APP_ID`, `META_APP_SECRET` | Facebook app (Messenger). Signs and verifies `page` webhooks. Blank: Meta features answer `503`. |
| `META_MESSENGER_CONFIG_ID` | Facebook Login for Business configuration |
| `META_INSTAGRAM_APP_ID`, `META_INSTAGRAM_APP_SECRET` | Instagram app. Verifies `instagram` webhooks. |
| `META_WEBHOOK_VERIFY_TOKEN` | Any string you choose; must match the dashboard. Blank always refuses the handshake. |
| `META_GRAPH_API_VERSION` | Graph version used in every Graph URL (production example: `v27.0`) |
| `META_TOKEN_KEY` | 32 random bytes, base64. Encrypts stored Meta tokens. Losing or changing it makes the stored connections unreadable. |
| `META_HIDE_VIEW_ONCE` | See [section 13](#13-disappearing-view-once-photos) |
| `META_HUMAN_AGENT_MESSENGER_APPROVED`, `META_HUMAN_AGENT_INSTAGRAM_APPROVED` | Set `true` only after Meta approved the Human Agent permission for that channel (replies 24 h to 7 days old use the `HUMAN_AGENT` tag) |
| `APP_BASE_URL` | Public backend URL (derived from `API_DOMAIN` in the production compose file) |
| `WEBHOOK_CONSUMERS` | Parallel webhook-queue consumers per backend instance (default 2) |

Timing and limits (`app.meta.*`, `app.outbound.*`) are in `backend/src/main/resources/application.yml`; the names are given in
each section below.

### Subscribing accounts

Meta sends an account's events only after the app is subscribed to that account.

- **Facebook Page.** Connecting a Page calls `POST graph.facebook.com/{version}/{page-id}/subscribed_apps` with
  `messages,message_echoes,message_reactions,message_edits,message_deliveries,message_reads`. A refusal fails the connect.
  Pages are subscribed one by one before any row is saved. If a later Page fails, the Pages this request already subscribed are
  unsubscribed again (`DELETE /{page-id}/subscribed_apps`, Bearer token), except a Page some organization has already connected
  (its stored connection keeps working). A failed clean-up is logged at WARN with the Page id and attached to the original
  failure as suppressed; the request still answers `502`.
- **Page list.** `GET /me/accounts` follows `paging.next` until the last page, so every granted Page is listed. A next link is
  followed only when it is `https` on `graph.facebook.com` (no userinfo, default port), with the token removed from the URL and
  sent as `Authorization: Bearer`; a link to any other host fails the request (`502`). After 40 pages
  (`GraphMetaOAuthClient.MAX_PAGE_LIST_PAGES`) it stops with a WARN.
- **Instagram account.** Connect and reconnect call
  `POST graph.instagram.com/{version}/{ig-id}/subscribed_apps?subscribed_fields=messages` with the account token as
  `Authorization: Bearer`, **before** the account is saved. Saving publishes `ChannelConnectedEvent`, which starts the history
  import, so a message sent while the import runs already arrives by webhook. Only `messages` is requested: unsends
  (`is_deleted`) arrive with it, but Instagram edits need their own field whose name is not verified against Meta's docs, so
  Instagram edits are not subscribed. A failure does not fail the connect (the import does not need webhooks):
  `InstagramWebhookSubscriber` logs `Instagram account <id> is not subscribed to webhooks: <reason>` at WARN (never the token or
  URL), and the account is saved with `webhook_subscription_failed_at` set. The API returns it as `webhookSubscriptionFailedAt`
  so an admin sees that live messages are not arriving. The scheduled check retries.
- **Scheduled check.** `WebhookSubscriptionCheckJob` runs once at startup (`ApplicationReadyEvent`, in the background on the
  bounded `profileLookupExecutor`) and then every `app.meta.subscription-check.interval` (6 h; `enabled: false` turns it off).
  For every connected Page and Instagram account whose token is not marked invalid it calls `GET /{id}/subscribed_apps` (Bearer
  token). A Page counts as subscribed when our app (matched by `app.meta.app-id`) has all four message fields; an Instagram
  account when `messages` is listed. Otherwise the job subscribes again. The outcome is stored in
  `webhook_subscription_failed_at` on both connection tables (null while subscribed), only when it changed and only while the row
  still holds the token that was used. A Graph code 190 or a permission error (200-299) marks the connection invalid through
  `MetaTokenStore` (see [section 11](#11-token-health)), so it is skipped until reconnected. One connection's failure is logged
  (id and error class) and the next is checked; a summary line counts checked, resubscribed and failed. A Page reconnect clears
  the column, since a Page is only saved once subscribed.
- **Check by hand.** `GET https://graph.instagram.com/{version}/{ig-id}/subscribed_apps` with the account token; `{"data":[]}`
  means no live events.

## 3. Receiving: the webhook endpoint

| Method | Path | Access | Behaviour |
|---|---|---|---|
| GET | `/api/meta/webhooks` | public (Meta's handshake) | `hub.mode=subscribe` and `hub.verify_token` equal to `app.meta.webhook.verify-token`: returns `hub.challenge` as text. Otherwise `403`. A blank verify token always refuses. |
| POST | `/api/meta/webhooks` | public (the signature is the check) | Verifies `X-Hub-Signature-256` over the raw body, stores the event, returns `200` fast so Meta does not retry. |

### Signature

- Header `X-Hub-Signature-256: sha256=<hex>`, HMAC-SHA256 over the raw request body. The body is read as raw text before JSON
  parsing, because the signature covers the exact bytes.
- Key by object: `page` uses `app.meta.app-secret`; `instagram` uses `app.meta.instagram.app-secret`. Each event is checked
  against the secret of its own product, so one app's secret cannot validate the other's events.
- Compared in constant time. The endpoint never accepts an unsigned event.

### Responses

| Case | Response |
|---|---|
| GET with wrong or missing verify token (including a blank configured token) | `403` |
| POST with missing header, another algorithm, or a signature mismatch | `401` |
| POST with invalid JSON (after a valid signature) | `400` |
| App secret not configured for the object | `503` |
| Other objects (for example WhatsApp) | `200`, not stored |

Bodies are generic problem details, as for the other endpoints.

### Storage

Table `meta_webhook_events` holds one row per verified delivery: `object` (`PAGE` or `INSTAGRAM`), the raw JSON `payload`,
`received_at`, `processed_at` (null until handled) and the queue columns `attempts`, `last_attempt_at` and `failed_at`. Rows are
stored only after the signature passes. Reception does not route to a tenant; the payload names a Page or Instagram account id
that processing maps to an organization.

### Webhook health

- `WebhookEventProcessor` sets `last_webhook_at` (injected `Clock`, same transaction) on every Page or Instagram account an event
  is routed to, even when it carries no message. An id no organization connected changes nothing. The value is returned as
  `lastWebhookAt` on connected Pages and accounts and shown on the Integrations page ("Last webhook 5 minutes ago" or "No webhook
  received yet").
- A refused delivery logs one WARN line (`Webhook delivery rejected: <exception class> (object <PAGE|INSTAGRAM|unknown>)`, never
  the body or signature) and counts `meta.webhook.deliveries{result=rejected}`.

## 4. Processing events

### Queue and claim

The request only verifies, stores, commits and answers `200`. After the commit, `WebhookEventPublisher` publishes the event id to
the durable quorum queue `meta.webhook.events` (RabbitMQ, publisher confirm awaited; a failed publish is only logged).

1. `WebhookEventConsumer` receives the id. `WebhookEventQueue.claim` takes the event if it is still pending (`processed_at` and
   `failed_at` null, not tried within `retry-backoff`) in one short transaction using `SELECT ... FOR UPDATE SKIP LOCKED`, adds
   one to `attempts`, sets `last_attempt_at` and commits. A done, given-up or held event is skipped, so a duplicate message is
   harmless and two consumers never process the same event.
2. `WebhookEventProcessor.processEntry` handles each `entry` in its own transaction.
3. When every entry succeeded, the event is marked processed (`processed_at`).

A failing entry rolls back only its own transaction; earlier entries stay stored. The event stays pending, the message is still
acknowledged (no redelivery loop) and the event is claimed again after `retry-backoff` (1 m). Every entry runs again, which is
safe because delivered messages are recorded in `meta_processed_messages`. The worker logs one WARN line with the event id, the
attempt number and the exception class, never the payload. After `max-attempts` (10), or when the event is older than `max-age`
(24 h), `failed_at` is set, a WARN line says it gave up, and the event is never claimed again.

**Sweeper.** `WebhookEventSweeper` (one instance at a time, advisory lock) runs every `app.meta.webhook.sweep.interval` (30 s) and
republishes each pending event nobody touched for `retry-backoff`: a failed publish, a broker that lost its queue, a crash
between commit and publish, and the retry of a failed attempt.

**Retention.** `WebhookEventRetentionJob` deletes processed events (with their raw payload) after `processed-retention` (14 d) and
failed ones after `failed-retention` (30 d), every `app.meta.webhook.retention.interval` (6 h).

A broker outage never fails a delivery and never turns `/actuator/health` red; events wait in PostgreSQL until the sweeper
publishes them.

**Unique-key race.** The same message can be written at once by a second worker (Meta's retry) or by the history import.
PostgreSQL reports the unique violation only after the other writer committed, and it poisons the transaction, so the worker runs
that entry once more in a fresh transaction: the rows are visible now and the message is skipped. The history import does the same
per message. A second violation in a row is a real failure.

### From entry to inbox

1. **Route.** For each `entry`, the id is a Page id (`page`) or an Instagram account id (`instagram`). Connected organizations are
   looked up in the connection tables; an id no organization connected is skipped.
2. **Parse.** `MessagingEventParser` turns each messaging event into a `NormalizedMessage` (product, Meta message id, customer id,
   direction, text or attachment label, time, attachments). Echoes are outbound. Events without a message id or any content are
   skipped.
3. **Deliver once per organization.** If `meta_processed_messages` already has the message it is skipped. Otherwise the row is
   saved and `IncomingMessageService.receive` stores it:
   - the customer (`participants`) and the conversation (organization, channel, thread = customer id) are found or created. A new
     conversation records the connected Page or Instagram account the webhook arrived on in `conversations.meta_page_id` or
     `instagram_account_id`; later messages never change it;
   - the message and its attachments (`message_attachments`, same organization, same transaction) are saved; an id the
     organization already has in `messages` is skipped, attachments included;
   - `inbox.service.inbound.MessageReceivedEvent` is published (assignment, live push, media copy, profile lookup react to it).
4. **Unconfirmed sends.** An outbound message (echo or sync) whose text equals a `SENDING` or `UNCERTAIN` message of the same
   conversation sent within 5 minutes confirms that row (Meta's id, `SENT`) instead of storing a second message. A `QUEUED` reply is
   never matched, because it was not sent.

### Attachments

Each `message.attachments[]` entry becomes a `NormalizedAttachment`:

| Meta type | Stored as |
|---|---|
| `image`, `video`, `audio`, `file` | kind `IMAGE`, `VIDEO`, `AUDIO`, `FILE`, with `payload.url` and `payload.name` when present |
| Instagram regular post (`ig_post`) | kind `IMAGE` named `Shared post`, label `[Shared post]`. Instagram sends no permalink, only `payload.url`, a signed `lookaside.fbsbx.com` CDN image, so it is copied like a photo (the signature expires). Its `payload.title` caption is never used. |
| Instagram shared link or reel (`share`, `ig_reel`, `reel`) | kind `LINK` titled `Shared post` (a reel's `payload.url` is an instagram.com page, not a video file; its caption is ignored) |
| `story_mention` | kind `LINK` titled `Story mention` (`payload.url` as `url`, the title as `fileName`, no content type) |
| any other type (`location`, `fallback`, ...) or no usable URL | dropped, never an error |

Only absolute `http` and `https` URLs are kept. A message without text takes the label of its first kept attachment:
`[Photo]`, `[Video]`, `[Voice message]`, `[Shared post]`, `[Story mention]`, otherwise `[Attachment]`.

### Edits and unsends

`MessagingEventParser.parseChanges` reads a `message_edit` object (`mid`, `text`, `num_edit`) as an edit and a `message` with
`is_deleted: true` as an unsend (`MessageChange`); a deleted message is never parsed as a new one. A change names the original
`mid`, so it skips the `meta_processed_messages` check and `MessageChangeService.apply` runs for each routed organization: the
message is looked up by organization and Meta id (another tenant's row is never touched; an unknown message is ignored at debug).
An edit replaces the body through `Message.correctBody`; an unsend replaces it with `[Unsent]`. Attachment rows and stored copies
are kept; only the body changes. An unsent message is never edited back. Only a real change publishes `MessageReceivedEvent`
(`newConversation` false, so no assignment), so open inboxes refresh through the usual `message.created` push, and a repeated
delivery does nothing.

### Delivery and read receipts

`MessagingEventParser.parseReceipts` reads, from each `messaging[]` event:

- Messenger `delivery` (`watermark`, epoch ms; `mids` ignored) as DELIVERED;
- Messenger `read` (`watermark`) as READ;
- Instagram `read` (`mid` of the message seen, field `messaging_seen`) as READ up to that message.

The customer is `sender.id`. Receipts run after the entry's messages, for each routed organization, through
`MessageStatusService.apply`: the conversation is found by organization, channel and customer id (another tenant's rows are never
touched; an unknown conversation is ignored), then one bulk `UPDATE` moves that conversation's outbound messages with
`sent_at <= watermark + 5 s` (our `sent_at` is taken after Meta answered, so it is slightly later than Meta's timestamp) to the new
status. DELIVERED moves `SENT` only; READ moves `SENT` and `DELIVERED`. `QUEUED`, `SENDING`, `UNCERTAIN` and `FAILED` never change
and a status never goes back, so receipts in any order give the same result and a redelivery changes nothing. A real change
publishes one `MessageStatusChangedEvent` per conversation, pushed as a `message.status` frame. For an Instagram `read`, the
covered point is the `sent_at` of the named message, if the organization has it in that conversation.

Instagram stays subscribed to `messages` only. Whether `messaging_seen` is the right field name for Instagram Login (and whether it
must be added to `subscribed_fields`) is not verified. The parser already reads an Instagram `read` event, so once verified, enabling
the field in the dashboard and adding it to `GraphInstagramOAuthClient.SUBSCRIBED_FIELDS` is all that is left.

### Replying from the right account

A conversation points at the connected account it belongs to: `meta_page_id` (Messenger) or `instagram_account_id` (Instagram), both
nullable foreign keys with `ON DELETE SET NULL` and a check that the one set matches the channel. `MessengerChannelClient` and
`InstagramChannelClient` send with that account's token, looked up by id and organization. A conversation with no recorded account
(older rows, or an account that was disconnected) falls back to the organization's account only when it has exactly one; with
several the reply is refused with `422` ("not linked to a connected account"), and with none `422` "no connected account". The
migration backfilled conversations of organizations that had exactly one account of the channel.

## 5. Incoming media

Meta's media URLs expire, so each attachment that arrived from Meta (webhook or history import) is copied once into
`stored_files`. The attachment row keeps the Meta link in `url` and `source_url` and points `stored_file_id` at the copy.
`MessageResponse.attachments[]` carries the Meta `url` until the copy exists, then `fileId` (and `url: null`). Members read the copy
only through `GET /api/organizations/{id}/files/{fileId}`, never through a public link. Rows copied under an older rule hold an
unsigned `/api/files/{id}` link in `url`; the API reads them as that `fileId` too.

- **When.** `inbox.service.media.AttachmentMirrorListener` reacts to `MessageReceivedEvent` after commit
  (`@TransactionalEventListener(AFTER_COMMIT)`) on the bounded `attachmentMirrorExecutor`, never inside the webhook transaction.
  After a history import (`HistoryImportedEvent`) it copies one batch (`mirror-batch-size`) of that organization's pending
  attachments. `AttachmentMirrorSweepJob` does the rest and every retry: every `mirror-sweep-delay`, one batch of attachments without
  a copy, younger than `mirror-max-age` (3 days), never tried first, then least recently tried. The sweep hands the batch to the same
  executor, so the scheduler thread never downloads.
- **Download (Adapter).** `MediaDownloader`, implemented by `HttpMediaDownloader` (JDK `HttpURLConnection`, connect and read
  timeouts `mirror-timeout`, no automatic redirects). SSRF guard on the URL and on every redirect hop (at most 3):
  `https` on the default port only; host equal to or under one of `mirror-allowed-host-suffixes` (`fbcdn.net`, `cdninstagram.com`,
  `fbsbx.com`, `facebook.com`); every address the host resolves to must be public (loopback, private, link-local, any-local,
  carrier-grade NAT, multicast and IPv6 unique-local are refused). A declared `Content-Length` over `mirror-max-bytes` (25 MB) is
  refused before reading; the body is read up to the cap plus one byte and then aborted.
- **Type.** The bytes must be one of the upload allow-list types (`AttachmentType`, magic bytes) of the attachment's kind. The
  declared type wins when it matches; otherwise (a CDN's `application/octet-stream`, a voice note sent as `video/mp4`) the first
  allowed type of that kind whose signature matches is used. Anything else is not stored.
- **Idempotence.** A copy is claimed with one atomic update (`mirror_attempted_at`, only when no copy exists and nobody tried within
  `mirror-retry-after`), so one worker downloads. The save locks the row (`SELECT ... FOR UPDATE`) and re-checks `stored_file_id`, so
  two workers, two instances or a replay never store two files.
- **Failure.** The Meta URL stays in `url` and the reason is logged with the attachment id (`MediaDownloadFailure`, never the URL or
  a token).
  - Transient (`UNRESOLVABLE_HOST`, `PRIVATE_ADDRESS`, `TOO_MANY_REDIRECTS`, `HTTP_ERROR`, `NETWORK`, or an unexpected error): retried
    by the sweep after `mirror-retry-after` until the attachment is older than `mirror-max-age`.
  - Permanent (`INVALID_URL`, `NOT_HTTPS`, `HOST_NOT_ALLOWED`, `TOO_LARGE`, `EMPTY`, or bytes of no allowed type;
    `MediaDownloadFailure.isPermanent`): given up. `AttachmentMirrorStore.giveUp` clears `source_url` under the same row lock as a
    save, so the row leaves the pending queries and the same 25 MB file is never downloaded again. `url` keeps the Meta link, so a later
    reconcile still recognizes the attachment and adds no duplicate.
- **Expired media.** `attachments[].available` is `false` for an attachment without a copy (no `fileId`, not a `LINK`) created more
  than `mirror-max-age` ago: its Meta link has expired. The inbox shows "Media no longer available" instead of a broken image, player
  or download link. An image or video whose link dies earlier gets the same notice when it fails to load.
- **Tenant scoping.** Every query and write carries the attachment's organization, and the file is stored for that organization.
- **Live update.** A stored copy publishes `AttachmentMirroredEvent`; `InboxRealtimeListener` sends the `participant.updated` push
  for that conversation, so open threads reload.
- **Skipped.** Attachments our agents sent (no `source_url`; the file is already ours) and `LINK` attachments (an instagram.com page,
  not media). No `PUBLIC_BASE_URL` is needed: the copy is read through the member route.

## 6. Customer profile lookup

The webhook carries only the sender id, so a new customer starts without a display name.

- **Trigger.** After the webhook transaction commits, `CustomerProfileListener` (an `AFTER_COMMIT` listener on
  `MessageReceivedEvent`, `@Async` on the bounded `profileLookupExecutor`) asks `ParticipantProfileService` whether the customer's
  profile is due: no name, never looked up, or the last lookup at least `picture-ttl` old.
- **Lookup.** `CustomerProfileClientFactory` picks the adapter for the channel and calls Graph with the connected account's decrypted
  token as `Authorization: Bearer`: Messenger `GET /{psid}?fields=name,profile_pic`; Instagram
  `GET /{igsid}?fields=name,username,profile_pic` (the username is used when there is no name). The HTTP call holds no database
  connection and the webhook never waits for it.
- **Store.** A second short transaction (`storeProfile`) keeps the name (never overwritten) and replaces the picture with the newer
  one, then a `participant.updated` realtime frame (`{"type":"participant.updated","conversationId":"..."}`) makes open inboxes refresh.
- **Failure.** Any failure (Graph error such as a missing permission or consent, timeout, no name, account gone) is logged at
  info or warn with the status only, never the token or the customer, and the lookup is tried again on the customer's next message.
- **Tuning.** `app.meta.profile-lookup.timeout` (3 s), `pool-size` (2), `queue-capacity` (100; a full queue drops the lookup, logged
  at info and counted in `meta.profile.lookup.dropped`), `shutdown-timeout` (10 s; the executor finishes queued lookups on shutdown).

### Profile picture

The customer's `profile_pic` URL is kept in `participants.profile_picture_url` (nullable `text`, `https` only, at most 2048
characters, also a CHECK constraint) with `profile_picture_fetched_at`. Meta picture URLs are signed and expire, and people change
pictures, so the stored link is refreshed: a lookup is due when the customer has no name, was never looked up, or
`profile_picture_fetched_at` is at least `app.meta.profile-lookup.picture-ttl` (default 12 h) old, and it runs on the next inbound
message. A lookup that finds no picture still stamps the time, so a customer without a picture is asked again only after the TTL.
A failed lookup changes nothing. A new picture link announces `participant.updated` like a new name.

After every completed history import (even one that stored no new message) and once at startup (across all organizations,
`import-refresh-limit` in total), `CustomerProfileListener` also looks up at most `app.meta.profile-lookup.import-refresh-limit`
(default 20; `0` turns it off) customers of that organization never looked up, newest conversations first, in one task on the same
bounded executor, so past conversations get pictures without a request storm.

The API returns the link as `avatarUrl` (conversation list and detail). The image is not downloaded, proxied or cached: the browser
loads the link directly (`<img>` with `referrerpolicy="no-referrer"`, not `next/image`, whose cache would keep a link that later
dies), and an expired link falls back to initials.

## 7. Sending replies: the outbound queue

A reply never calls Meta inside the request. `POST .../messages` (and `.../messages/attachments`) first check what can be answered
at once, in this order: membership (`404`), `MessagingEligibilityService` (reply window, `422`) and `ChannelClient.requireSendable`
(account connected, stored token readable, token not rejected by Meta earlier: `422`; no Meta call). Then
`OutgoingMessageRecorder.recordQueued` (a separate bean, so its `@Transactional` applies) stores the message as `QUEUED`
(`next_attempt_at` = now, no Meta id), with its attachment row for a file, in one transaction, and the API answers `202`.
`OutgoingMessageService.send` itself is not transactional: it holds no database connection for Meta. The file of an attachment reply
is stored before the job is published and kept until the send is final.

**Publish.** `recordQueued` publishes `OutboundMessageQueued` inside the transaction; `OutboundMessagePublisher`
(`@TransactionalEventListener(AFTER_COMMIT)`) sends only the message id to a durable quorum queue and waits for the broker's confirm.
A failed publish is only logged.

**Shards and order.** `app.outbound.shards` (4) queues `outbound.messages.0..3` are declared by `OutboundQueueConfig`, each with one
consumer thread (listener concurrency `1-1`). `OutboundQueues.queueFor` maps a conversation id to `floorMod(hashCode, shards)`, so the
replies of one conversation share a queue and are sent one at a time in order, while other conversations run in parallel. The claim
also refuses a reply while an earlier reply (`sent_at`, `id`) of the same conversation is still `QUEUED` or `SENDING`, so a reply that
overtook a throttled one waits and the sweeper publishes it again later. Two requests of one conversation committing at the same
moment have no defined order. Changing the shard count while replies are queued can reorder those once.

**Claim.** `OutboundMessageConsumer` receives the id and `OutboundMessageQueue.claim` runs one statement:

```sql
UPDATE messages SET status = 'SENDING', attempts = attempts + 1, last_attempt_at = now ...
WHERE id = ? AND status = 'QUEUED' AND next_attempt_at <= now
  AND NOT EXISTS (earlier unsent reply of the conversation)
```

Zero rows: skip (taken, not due, not queued, or behind an earlier reply). The winner re-checks the reply window, calls the channel
adapter (a text with `ChannelClient.send`, a file with `AttachmentChannelClient.sendAttachment` and a fresh signed link), then settles
with another conditional update that only applies to a `SENDING` row:

| Outcome | Exception | New state |
|---|---|---|
| Accepted | none | `SENT` with Meta's id (nothing changes if the echo confirmed it first) |
| Certain, worth retrying | `ChannelThrottledException`; `ChannelUnreachableException` (refused, connect timeout, unknown host: the request never left) | back to `QUEUED`, due in Meta's regain time or `retry-backoff` times the attempt number; after `max-attempts`: `FAILED` `RETRIES_EXHAUSTED` |
| Certain, final | `MessagingWindowClosedException` | `FAILED` `WINDOW_CLOSED` |
| Certain, final | `ChannelTokenExpiredException`, `TokenDecryptionException` | `FAILED` `TOKEN_INVALID` |
| Certain, final | any other `ChannelSendFailedException`, `ChannelNotConnectedException`, `ConversationNotLinkedException`, `UnsupportedAttachmentException` | `FAILED` `SEND_FAILED` |
| Unknown | `ChannelDeliveryUnknownException` (read timeout, reset, unreadable answer) or any unclassified error | `UNCERTAIN`, never retried |

Meta's Send API has no idempotency key, so a request that may have reached Meta is never sent again by the queue. An `UNCERTAIN` row
is confirmed by the webhook echo (or the sync) of the same text within 5 minutes; otherwise the agent resends by hand. A `FAILED`
reply deletes its attachment row and then its stored file. The consumer acknowledges every message whatever happens, so the broker
never redelivers in a loop; a result that could not be stored leaves the reply `SENDING`.

**Echo.** `IncomingMessageService` matches an outbound echo or sync message to a reply in `SENDING` or `UNCERTAIN` with the same text
and confirms it (Meta's id, `SENT`) instead of storing a second row. The consumer's late `markSent` then updates zero rows. An echo
that arrives after `SENT` is deduped by the organization's `externalMessageId` check.

**Sweeper.** `OutboundMessageSweeper` (advisory lock `job:outbound-message-sweeper`, every `app.outbound.sweep.interval`, 10 s) first
moves `SENDING` rows claimed longer than `sending-timeout` (2 m, longer than the Meta read timeout) to `UNCERTAIN`, never back to
`QUEUED`, because a consumer that died mid-call may have reached Meta. Then it republishes each `QUEUED` reply that is due and
untouched for `republish-after` (15 s), oldest first, at most `batch-size`, and marks them touched: a failed publish, a broker that
lost its queue, a crash between commit and publish, a retry whose wait is over, a reply skipped behind an earlier one. A duplicate
message is harmless because the claim is atomic.

**Why the retry wait lives in PostgreSQL.** A retry goes back to `QUEUED` with a due time instead of a TTL queue that dead-letters into
the shard queue: the wait can be Meta's own regain time per message (a TTL queue has one fixed delay or needs one queue per delay),
the state is in the one row the sweeper and the claim already read, and it needs no extra topology. The cost is that the wait is rounded
up to the sweep interval plus `republish-after` (at most about 25 s).

**Settings** (all in `application.yml`): `app.outbound.shards`, `max-attempts` (5), `retry-backoff` (30 s), `republish-after` (15 s),
`sending-timeout` (2 m), `batch-size` (100), `sweep.interval` (10 s). Columns on `messages`: `attempts`, `next_attempt_at`,
`last_attempt_at`, with partial indexes for the sweeper, the claim's ordering check and echo matching.

## 8. Importing past conversations

Webhooks only deliver messages sent after the connection, so the history of a connected Page or Instagram account is read once
through the Graph conversations API and stored through the same `IncomingMessageService` as a webhook message (so deduplication,
account linking and tenant scoping live in one place). Nothing is exposed over HTTP: it starts by itself.

- **Trigger (Observer).** `MetaPageService` and `InstagramConnectService` publish `ChannelConnectedEvent` after saving the connection;
  `HistoryImportTrigger` hears it after commit and queues the import on a small bounded executor (`HistoryImportScheduler`). The
  connect request never waits for it and never fails because of it. At `ApplicationReadyEvent` the same trigger queues every
  connection whose `history_imported_at` is null (one sequential job). A full queue drops the job; the next start picks it up.
- **Read (Adapter, Factory, Template Method).** `ConversationHistoryClient` with `MessengerHistoryClient`
  (`GET graph.facebook.com/{version}/{page-id}/conversations?platform=messenger`) and `InstagramHistoryClient`
  (`graph.instagram.com/{version}/{ig-id}/conversations?platform=instagram`), chosen by `ConversationHistoryClientFactory`.
  - Fields: `participants,messages.limit(N){id,message,from,created_time,attachments{mime_type,name,file_url,image_data{url},video_data{url}}}`.
    Each attachment is read as `image_data.url` (image), `video_data.url` (video), else `file_url` with its kind from `mime_type`
    (`image/*`, `video/*`, `audio/*`, anything else a file); `name` and `mime_type` are kept. Anything else, or a non-http(s) URL, is
    skipped.
  - Fallback: if Graph rejects these fields on the first request (HTTP 400, Graph code 100; permission and token errors are not
    retried), that request is sent once more with the plain fields `participants,messages.limit(N){id,message,from,created_time}`, a
    warning is logged without URL or token, and the import continues with labels only. The fallback is per import, never remembered.
  - Instagram shares: a message with blank text and no attachments (a shared post or reel) is looked up on its own with
    `GET /{message-id}?fields=shares` (the `GraphHistoryClient.linksOf` hook, overridden only by `InstagramHistoryClient`; asking for
    `shares` inside the conversation list makes Graph hang for about 150 s). Each `shares.data[].link` with an http(s) URL becomes a
    `LINK` attachment titled `Shared post` and the text becomes `[Shared post]`. The lookup uses the same request path, error mapping
    and timeout, counts toward `max-graph-pages`, and is not sent once the cap is reached; a failure or timeout is logged by reason
    only and leaves that message `[Attachment]`, never failing the import.
  - Paging: `paging.next` (conversations and each conversation's nested `messages` edge) is followed only when the parsed link is
    `https` on the configured Graph host (no userinfo, default port); its embedded `access_token` is stripped, so the token is never
    sent twice. A conversation's messages edge is followed until `messages-per-conversation` or the total cap is reached, then the import
    reports `truncated`. A repeating paging link, or more than `max-graph-pages` Graph requests in one import, ends the paging (marked
    truncated, no error), so a looping answer cannot hold a worker thread.
  - The Graph version is `META_GRAPH_API_VERSION`.
- **Direction.** A message sent by the Page or Instagram account itself is outbound; anything else is inbound from the other
  participant. Conversations and messages arrive newest first; each conversation is stored oldest message first so its last activity
  ends up right.
- **Transactions.** Meta is read page by page and every message is stored in its own short transaction (`HistoryImportService` is not
  transactional; `HistoryAccountStore` holds the short reads and the mark), so no connection is held across a Meta call. A Meta failure
  part-way keeps what was stored and leaves `history_imported_at` empty; a re-run continues because storing is idempotent. One import per
  account runs at a time across instances (see the advisory-lock rules in [deployment.md](deployment.md#9-running-more-than-one-backend-instance)).
- **Failures.** A permission or fetch failure is remembered on the connection (`history_import_error` `PERMISSION` or `FETCH`,
  `history_import_failed_at`; never Meta's text or the token) and shown on the Integrations screen; the next successful run clears it.
  The import stays pending, so a restart or reconnect retries.
- **Reconcile.** `IncomingMessageService.importHistorical` returns `INSERTED`, `UPDATED` or `UNCHANGED` (`HistoryMessageOutcome`), and
  `HistoryImportResult` counts each. A message the organization already has (looked up by organization and Meta message id) goes to
  `MessageReconciler`, which only adds and corrects: the body is replaced through `Message.correctBody` when Meta's text differs (the
  bare `[Attachment]` label of a message Meta returned without media never overwrites a body), and attachments Meta returns that the row
  lacks are added as Meta media. An attachment is known when its Meta URL equals a stored `url` or `source_url`, so a copied one is
  never added twice; at most as many are added as Meta returns more than the row holds, so an attachment our agent sent or a Meta link
  that changed never duplicates. Nothing absent from Meta is deleted; sender, conversation, direction, `sent_at` and read state never
  change. A re-run is a no-op. Only the import reconciles: a duplicate webhook leaves the row alone.
- **Media.** Added attachments have a `source_url` and no copy yet, so the `HistoryImportedEvent` mirror batch and the sweep copy them
  (never a `LINK`; a shared post is an `IMAGE`, so it is copied). A reconnect turns a label-only shared post into `[Shared post]` with its
  `LINK` added once.
- **Realtime.** Imported messages publish no `MessageReceivedEvent`; one `HistoryImportedEvent` per import becomes one `inbox.refresh`
  push (after a completed run, or after a failed one that inserted or updated something).
- **What Meta does not return.** Only the newest messages per conversation within the limits; conversations older than Meta keeps;
  attachment files themselves (the URL is stored and then copied, see [section 5](#5-incoming-media)); story replies and story mentions
  (kept as their label; a story mention arriving by webhook is kept as a `LINK`); people who blocked the Page. The connection needs
  `pages_messaging` or `instagram_manage_messages`. Permission and token errors (Graph codes 10, 190, 200 to 299) are logged by code only.

## 9. Recent-message sync

The webhook is not guaranteed: Meta stops retrying after a while, our endpoint can be down or misconfigured, and an account can be
unsubscribed. A message that never reaches us would stay missing, so `MetaSyncJob` reads the newest messages of every connected Page
and Instagram account and stores what is missing.

- **When.** Once at startup for every connection (not only never-imported ones, so a downtime gap is closed), then every
  `app.meta.sync.interval` (10 m; the first scheduled run waits one interval).
- **How.** `HistoryImportService.syncRecent` reuses the history import (adapter per channel, `IncomingMessageService.importHistorical`,
  `MessageReconciler`) with `HistoryBounds` that carry a `since`. Conversations are read newest first and the run stops at the first
  conversation, and inside a conversation at the first message, older than `last_synced_at` minus `app.meta.sync.overlap` (15 m;
  `first-window` 1 d for an account never synced). A quiet account costs one Graph request and a long gap is read in full.
  `max-conversations` (1000) and `messages-per-conversation` (200) are safety ceilings; a run that reaches one logs a WARN and still
  advances `last_synced_at`. Idempotent: a missing message is stored, an existing one is left or reconciled, nothing is deleted, and a
  second run stores nothing.
- **Isolation.** One account failing (token, Graph error, permission) is logged at WARN with its id and the error class and never
  stops the others. An account whose import or sync is already running is skipped (`HistoryImportInProgressException`). The run never
  holds the scheduler thread; a run that finds the previous one still going is dropped.
- **Fair scheduling.** The accounts of a run are queued round-robin across organizations (the first account of every organization, then
  the second of each, ...), so one organization with many accounts cannot push the others to the end. Up to `app.meta.sync.parallelism`
  (4) workers on `metaSyncExecutor` (a pool of that size, no queue) take the next account from the shared queue. Each account's read
  has a time budget, `app.meta.sync.account-budget` (2 m), checked between conversations; a read that runs out of time stops like one
  that reaches a safety ceiling (WARN, `last_synced_at` advances).
- **State.** A successful sync sets `last_synced_at` on `meta_connected_pages` and `meta_connected_accounts`. A sync never touches
  `history_imported_at` or the import error columns.
- **Log.** One INFO line per run (accounts, stored, failed, backed off), never tokens or message text.
- **Settings.** `app.meta.sync.enabled` (true; false turns it off), `interval`, `overlap`, `first-window`, `max-conversations`,
  `messages-per-conversation`, `parallelism`, `account-budget`.

## 10. Graph rate limits

Based on Meta's [Rate Limits](https://developers.facebook.com/docs/graph-api/overview/rate-limiting) page (checked 2026-12):

- **Headers.** `X-App-Usage` is a JSON object of whole percentages for the app over a rolling hour (`call_count`, `total_time`,
  `total_cputime`). `X-Business-Use-Case-Usage` maps each business object id to a list of usage objects (`type` such as `messenger`,
  `instagram`, `pages`; the same three percentages; `estimated_time_to_regain_access` in **minutes**).
- **Codes.** `4` app limit; `17` user limit; `32` Pages call with a user token; `613` custom limit; business use case limits `80001`
  (Pages), `80002` (Instagram), `80006` (Messenger), and others in the `80000`-`80014` range. Meta gives no retry interval of its own:
  stop calling, read the headers, wait for `estimated_time_to_regain_access`.

What Connecta does (`GraphRateLimiter`, `GraphUsage`, `GraphErrors`):

- **Reads (history import and sync).** Every Graph answer of `GraphHistoryClient`, successful or not, is checked. Code 4, or any
  `X-App-Usage` figure at `app.meta.rate-limit.app-usage-threshold` (90 %), is an **app** throttle; codes 17, 32, 613 and 80000-80014,
  a regain time above 0, or any business use case figure at the threshold is an **account** throttle. The read ends at once with
  `GraphThrottledException` (a `HistoryFetchException`, so a full import records a FETCH failure and is retried at the next start; what
  was stored stays).
- **Back-off.** `HistoryImportService` records the throttle for the account (or the whole app) in `GraphRateLimiter`, in memory: until
  now plus Meta's regain time, else a full-jitter wait, a random share of `base-backoff` (5 m) x 2^(n-1) capped at `max-backoff` (1 h),
  where n counts throttles in a row (a successful read resets it). While an account is backed off it is not read; while the app is
  backed off no account is read, and the sync workers stop and leave the rest of the run for the next interval.
- **Sends.** Never consult the back-off and are never retried by the request. A throttle code on a send is `ChannelThrottledException`:
  the API answers `503` "Meta is limiting messages right now. The message was not sent; try again later." with `Retry-After` in seconds
  when Meta gave a regain time. (The outbound queue retries it, see [section 7](#7-sending-replies-the-outbound-queue).)
- **Ceiling.** The back-off is per server instance and forgotten on restart; Meta's next refusal sets it again.

## 11. Token health

Every Meta call depends on a stored token, and tokens stop working: an Instagram long-lived token expires after 60 days, and any token
dies when the user changes their password, removes the app or revokes a permission.

- **Columns.** `meta_connected_accounts.token_expires_at` (from the long-lived token's `expires_in`; null for rows connected before it
  was stored) and `token_invalid_at` on `meta_connected_pages` and `meta_connected_accounts` (set when Meta rejects the token; null
  while it works).
- **Refresh (Instagram only; Page tokens from a long-lived user token do not expire).** `InstagramTokenRefreshJob` runs every
  `app.meta.token-refresh.interval` (12 h; the first run waits one interval). It picks every valid Instagram token that expires within
  `refresh-before` (10 d) or has no known expiry, and that is at least 24 hours old (`updated_at`, which only changes when a token is
  stored). It calls
  `GET https://graph.instagram.com/refresh_access_token?grant_type=ig_refresh_token&access_token=...` (unversioned, as documented by
  Meta: the token must be at least 24 hours old and not expired, and the user must have granted `instagram_business_basic`; the
  refreshed token lasts another 60 days; a token not refreshed within 60 days expires for good) and stores the new encrypted token and
  `now + expires_in`.
- **Concurrency.** No transaction is held during the Meta call. The write is a conditional update
  (`MetaConnectedAccountRepository.replaceToken`: `where id = ? and access_token_encrypted = <the token refreshed> and token_invalid_at
  is null`), so two runs refreshing the same token, or a refresh racing a reconnect, never both write: the loser changes no row.
- **Rejections.** Graph code 190 or a permission error (200-299) means only a reconnect helps (`GraphErrors.tokenRejected`).
  - Send: `GraphMessagingClient` maps it to `ChannelTokenExpiredException`, marks the conversation's Page or account invalid in its own
    short transaction (`MetaTokenStore`, after the non-transactional Meta call), and the API answers `422` "Meta no longer accepts this
    channel's access. Reconnect this channel." (text, attachment and product share). Codes 10 and 551 stay a closed window.
  - Import and sync: `HistoryImportService` marks the connection invalid on a `HistoryPermissionException` (190, 10 or 200-299 on the
    conversations edge). `HistoryAccountStore.pending()` (startup import) and `connected()` (sync) skip invalid connections, so a
    PERMISSION failure no longer retries on every restart and interval.
  - Refresh: a rejected refresh marks the account invalid; any other failure is logged by class and retried next run. One account never
    stops the others.
- Every mark is conditional on the token that was rejected (`where access_token_encrypted = ?`), so a reconnect that stored a new token
  in the meantime is never marked invalid by a late failure of the old one.
- **Reconnect.** `MetaConnectedAccount.refresh` (Instagram connect) and `MetaConnectedPage.replace` (Messenger Page connect) store the
  new token and clear `token_invalid_at`.
- **Logs.** Ids, counts, Graph codes and error classes only, never a token.

## 12. Disconnect, deauthorize and data deletion

- **Disconnect (ADMIN).** `DELETE /api/organizations/{id}/meta/pages/{connectionId}` and `.../meta/instagram/{connectionId}` answer
  `204`. The service looks the row up by id and organization (another tenant's id is `404`), unsubscribes the app at Meta
  (`DELETE /{id}/subscribed_apps`; skipped while another organization still has the same Page or account connected, since the
  subscription is per Page or account; best effort, since a revoked token cannot do it: a failure is logged by class and the row is
  still removed), then deletes the row with its token. `conversations.meta_page_id` and `instagram_account_id` are `ON DELETE SET NULL`,
  so conversations and messages stay in the inbox, unlinked. Reconnecting creates a new row.
- **Callbacks.** Meta posts a form field `signed_request` = `base64url(HMAC-SHA256(payload, app secret)) + "." + base64url(JSON
  payload)`, the payload holding `algorithm` (`HMAC-SHA256`), `issued_at` and `user_id`. `MetaSignedRequests` checks it against both app
  secrets in constant time; the matching secret says which app sent it (the two apps have different secrets and their user ids are
  different namespaces), so one URL per callback serves both apps. Malformed, wrong algorithm, no `user_id` or no matching secret is
  `401` and changes nothing; neither secret configured is `503`.
- **Mapping Meta's user id to connections.**
  - Instagram (Instagram Login): `user_id` is the Instagram professional account id, stored as
    `meta_connected_accounts.external_account_id`. Every organization's row for it is affected.
  - Facebook (Facebook Login for Business): `user_id` is the app-scoped id of the person who granted access. The grant stores it in
    `meta_authorizations.meta_user_id`, read from `GET /me?fields=id` when the grant is saved. The affected connections are the Pages
    of the organizations whose grant that user made (one grant per organization).
  - Limitation: grants stored before that column existed have no `meta_user_id`, so a callback for their user finds nothing (logged as
    0 connections). Their Pages are still caught by token health the first time Meta rejects the token; reconnecting Facebook records
    the id.
- **Deauthorize.** Instagram accounts get `token_invalid_at` (send answers `422` "Reconnect this channel"; sync and import skip them).
  Facebook: the Pages get `token_invalid_at` and the grant (a dead user token) is deleted, so the Integrations page asks to connect
  Facebook again. Unknown user: `200`, no change.
- **Data deletion.** The same lookup, but the rows and their tokens are deleted (conversations stay, unlinked). The answer is Meta's
  required `{"url", "confirmation_code"}`. The code is `base64url(issuedAt|nonce) + "." + HMAC` with the same app secret, so
  `GET /api/meta/data-deletion/{code}` (public) recognises a code it issued without a table: storing a record about a person who asked
  to be deleted would defeat the request. Deletion runs inside the callback, so a known code is always `COMPLETED`; any other value is
  `404`.
- **Meta requirement** (to re-check against Meta's live docs before release): the data-deletion callback needs a public HTTPS endpoint
  that parses `signed_request`, deletes the data and returns JSON with `url` and `confirmation_code`; the Deauthorize callback receives
  the same `signed_request` and only needs a `200`. Both work only on the public `APP_BASE_URL` (HTTPS on the VPS).
- **Logs.** Product, counts and error classes only, never a user id or a token.

## 13. Disappearing (view-once) photos

Instagram sends a view-once photo as two events with the identical millisecond `timestamp` (echo first, ids differ): the sender's echo
(`is_echo: true`, attachment `type: "ephemeral"`, no url) and the receiver's event (a normal `image` with a signed CDN url). The
Instagram messages API returns no attachments for it (`is_unsupported`).

- **Label.** The parser (`MessagingEventParser`, table `EPHEMERAL_LABELS`) turns `ephemeral` into a message with no attachment and the
  body `[Disappearing photo]`; the thread shows "Disappearing photo. It isn't kept or shown here."
- **Switch** `app.meta.view-once.hide` (env `META_HIDE_VIEW_ONCE`, default `false`).
  - **Off:** a received view-once photo is kept permanently, copied into our storage and shown to every agent like any photo, because
    nothing tells its event apart on its own.
  - **On:** it is stored as the message `[Disappearing photo]` with no attachment: the file is never downloaded, copied or stored and no
    url is kept (the row and time stay).
- **Recognising it.** Every `ephemeral` echo is recorded in `meta_view_once_marks` (timestamp in ms), even when the sender's account is
  not connected (the processor records before routing). A received image whose timestamp is marked is treated as view-once (hide on).
  If the echo arrives after the photo, the organization's stored received photo with that `sent_at` is converted in place (body
  replaced, attachment rows and stored files deleted); this runs for the organizations the echo is routed to, so an echo for an
  unconnected sender cannot convert a photo stored earlier.
- **Cleanup.** `ViewOnceMarkSweepJob` deletes marks older than `app.meta.view-once.mark-ttl` (1 h) every `cleanup-interval` (10 m).
- **Heuristic.** The timestamp is the only value shared by the two events. Two unrelated messages in the same millisecond could be
  confused, so the window is short and a mark is a bare number (no tenant data, no content); the wrong outcome is a hidden photo, never
  an exposed one.
- History import and the recent-message sync never change a `[Disappearing photo]` message (`MessageReconciler`).

## 14. Security rules for tokens

A token in a URL can land in a proxy log or in a wrapped exception message
(`I/O error on GET request for "https://...?access_token=..."`). Therefore:

- Every access token travels as `Authorization: Bearer` (`GraphAuth.bearer`): page and user tokens in `listPages`, `subscribePage`,
  `unsubscribePage`, `isPageSubscribed`, `fetchUserId`, the Instagram `/me` and `subscribed_apps` calls, and every send, profile and
  history call.
- Still in the query string (Meta documents these as GET; not verified otherwise): Facebook `exchangeCode` (`client_secret`, `code`),
  Facebook `extendToken` (`client_secret`, `fb_exchange_token`), Instagram `extendToken` (`ig_exchange_token`: `client_secret`,
  `access_token`) and Instagram `refreshToken` (`ig_refresh_token`: `access_token`). They are the only calls that put a credential in a
  URL, and the next rule keeps it out of logs. The Instagram `exchangeCode` already uses a POST form body.
- A failure that names the request URL is rethrown with `GraphAuth.scrubbed(e)` (`ScrubbedCauseException`): a copy of the cause chain
  with the original class name and stack trace but with every query string and `access_token`, `client_secret`, `code` and
  `*_exchange_token` value removed from each message. The OAuth clients, the messaging client and the history client use it, so neither
  the message nor any cause of the exceptions they throw (and so the catch-all log of `GlobalExceptionHandler`) can carry a credential.
- Paging links from Meta are stripped of their `access_token` before they are followed (`GraphAuth.withoutToken`).
- Tokens are stored encrypted with `META_TOKEN_KEY`. Logs carry ids, counts, Graph codes and error classes only; tests capture the log
  output to prove it.

## 15. Metrics and alerts

All meters are Micrometer meters on `/actuator/prometheus` (names as Prometheus shows them). Tag values come from small enums only:
never an id, token, message text or Graph error message, and no raw Graph code (`MessagingMetrics` maps a failure by its exception
type). Meters are in `meta.service.webhook.MessagingMetrics` unless noted.

| Meter | Tags | Meaning |
|---|---|---|
| `meta.webhook.deliveries` (`_total`) | `result`: accepted, rejected | Webhook posts at intake (`WebhookIntakeService`) |
| `meta.webhook.processing` (`_total`) | `result`: processed, retried, failed | Consumer outcome per event (`WebhookEventConsumer`); `failed` means given up |
| `meta.webhook.backlog.size` (gauge) | none | Events neither processed nor failed (`WebhookBacklogGauges`) |
| `meta.webhook.backlog.age.seconds` (gauge) | none | Age of the oldest such event, 0 when none. Both gauges read one snapshot refreshed at most every 15 s, so scraping costs no extra database hit |
| `meta.outbound.backlog.size` (gauge) | `status`: queued, sending, retry_waiting | Replies waiting, replies claimed by a consumer, and QUEUED replies not due yet (`OutboundBacklogGauges`) |
| `meta.outbound.queue.wait` (timer) | none | Time from a reply being written to its first claim (`OutboundDeliveryMetrics`). Grows when a conversation is held up although every Meta call is fast |
| `meta.outbound.delivery` (timer) | `outcome`: sent, failed, uncertain | Time from a reply being written to its final state, retries included |
| `meta.outbound.backlog.age.seconds` (gauge) | none | Age of the oldest QUEUED reply since it was written, 0 when none |
| `messaging.send` (`_total`) | `channel`: messenger, instagram; `outcome`: sent, window_closed, throttled, token_rejected, failed, unknown | Every send request made to Meta (text, attachment, product share) in `GraphMessagingClient`. A refusal before any request (reply window closed) is not counted |
| `meta.sync.runs` (`_total`) | `result`: completed, paused, failed | Recent-message sync runs; `paused` = the app was backed off and accounts were left for the next run |
| `meta.sync.accounts` (`_total`) | `result`: synced, skipped, backed_off, failed | Accounts per run; `skipped` = an import was running |
| `meta.sync.duration` (timer) | none | Duration of a sync run |
| `meta.history.import` (`_total`) | `kind`: full, sync; `result`: completed, missing, throttled, in_progress, permission, failed | Every `HistoryImportService` read |
| `meta.history.import.duration` (timer) | `kind` | Its duration |
| `meta.token.refresh` (`_total`) | `result`: refreshed, invalid, error | Instagram token refresh per account |
| `meta.subscription.check` (`_total`) | `result`: healthy, resubscribed, invalid, failed | Webhook subscription check per connection |
| `meta.graph.backoff` (`_total`) | `scope`: app, account | Times `GraphRateLimiter` started a back-off |
| `executor.active.threads`, `executor.queued.tasks`, `executor.pool.size.threads` | `name`: `metaSyncExecutor`, `historyImportExecutor`, `profileLookupExecutor`, `attachmentMirrorExecutor` | Spring Boot binds every `ThreadPoolTaskExecutor` bean automatically |
| `meta.profile.lookup.dropped`, `attachments.mirror.dropped` (`_total`) | none | Tasks dropped by a full queue |

Not metered: message status receipts (the stored `status` column is the record).

**Alert rules** are in `ops/prometheus/alerts.yml` (group `connecta-messaging`):

| Alert | Fires when |
|---|---|
| `WebhookBacklogOld` | the oldest pending webhook event is over 5 min old |
| `WebhookEventsFailing` | the failed rate is above 0 for 10 min |
| `SendFailureRatioHigh` | non-sent, non-window_closed sends exceed 20 % for 15 min (at least 5 sends) |
| `TokenRefreshFailing` | any invalid or error refresh in 6 h |
| `MessageSyncFailing` | a failed sync run or account in 30 min |
| `OutboundQueueStalled` | the oldest QUEUED reply is over 2 min old for 2 min |

The panels are in `ops/grafana/connecta-dashboard.json` (row "Messaging"). The scrape endpoint is protected (ADMIN token or
`X-Scrape-Token`); see [deployment.md](deployment.md#7-monitoring).

## 16. Design patterns used

| Pattern | Where |
|---|---|
| Template Method | webhook intake skeleton: verify, parse, dedupe, persist; per-channel parsing step. The history clients also share a template (`GraphHistoryClient`) |
| Adapter | `ChannelClient` (Messenger and Instagram), `ConversationHistoryClient`, customer profile clients, `MediaDownloader` / `HttpMediaDownloader` |
| Factory | `ConversationHistoryClientFactory`, `CustomerProfileClientFactory`: pick the adapter for a channel |
| Observer | `MessageReceivedEvent`, `ChannelConnectedEvent`, `HistoryImportedEvent`, `AttachmentMirroredEvent`, `MessageStatusChangedEvent` with `@TransactionalEventListener` listeners |
| Producer-Consumer | RabbitMQ queues for webhook events and outbound replies, with PostgreSQL as source of truth and sweepers |

## 17. Known limits and unverified points

- Behaviour against real Meta traffic is only partly verified. History reading is the one verified live (a Page token with Bearer against
  `graph.facebook.com`); Messenger send and profile, and everything on `graph.instagram.com`, are exercised against stubs. The
  `profile_pic` field on live Messenger and Instagram profiles is not verified. Throttle codes and timeouts are simulated.
- Instagram edits and `messaging_seen` field names are not verified against Meta's docs (see [section 4](#delivery-and-read-receipts)).
- The Graph back-off is per instance and in memory (see [section 10](#10-graph-rate-limits)).
- A webhook callback for a Facebook user whose grant predates `meta_user_id` finds no connections (see [section 12](#12-disconnect-deauthorize-and-data-deletion)).
- The data-deletion and deauthorize requirements should be re-checked against Meta's live docs before release.
