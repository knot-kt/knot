# Knot v1.0 Architecture

## 1. The 80% Infrastructure Wheel vs. 20% Product Strategy SPI

Knot is engineered around a strict separation of concerns:

```
┌────────────────────────────────────────────────────────────────────┐
│                     20% Product Strategy Layer                     │
│  product-contracts · product-server (SubstrateHandler) · product-app │
└─────────────────────────────────┬──────────────────────────────────┘
                                  │ SPI / Contracts
┌─────────────────────────────────▼──────────────────────────────────┐
│                   80% Knot Infrastructure Wheel                    │
│  knot-contracts · knot-auth · knot-sync-db · knot-realtime         │
│  knot-media · knot-substrate-koog · knot-design-m3 · knot-cli      │
└────────────────────────────────────────────────────────────────────┘
```

- **80% Infrastructure (`knot-*`)**: Handles authentication, SQLite persistence, cursor-based delta sync, WebSocket reconnect/idempotency, media upload/download, transactional outbox AI orchestration, and Material 3 Expressive adaptive navigation.
- **20% Product Strategy (`deg26`, or your `knot create` product)**: Defines domain entities, implements `SubstrateHandler` for server-side intelligence, and composes screens inside `KnotTheme` + `KnotAdaptiveScaffold`.

---

## 2. Offline-First SQLite + WebSocket Idempotency Flow

Knot treats the client SQLite database (`knot-sync-db` backed by `androidx-sqlite-bundled`) as the immediate source of truth for UI rendering:

1. **Optimistic Local Write**: User actions write immediately to local SQLite with a client-generated idempotency key (`clientMutationId`) and a pending outbox state.
2. **Idempotent Dispatch**: When connectivity is available, mutations are sent over HTTP/WebSocket. The server deduplicates by `clientMutationId` so retries after flaky mobile networks never create duplicate messages or pulses.
3. **Monotonic Cursor Sync**: On WebSocket connect/reconnect, the client sends its last persisted `syncCursor`. The server streams missed deltas in order before switching to live fan-out.
4. **Canonical Reconciliation**: Server-confirmed records update the local SQLite row in place, clearing the pending state without UI flicker.

---

## 3. Zero-UI-Intrusion Koog + DeepSeek Transactional Outbox

AI capabilities in Knot (`knot-substrate-koog`) are **invisible to the client UI** by default — there are no mandatory "AI chat bubbles" or blocking spinners:

```
Client Mutation ──► Domain DB Commit + Outbox Row (Single Transaction)
                           │
                           ▼
                Outbox Dispatcher Worker
                           │
                           ▼
           Koog Agent + DeepSeek Provider
                           │
                           ▼
          Product SubstrateHandler.handle(context)
                           │
            ┌──────────────┴──────────────┐
            ▼                             ▼
   Enrich / Route / Summarize     NoOp (Silent Pass)
            │
            ▼
   Emit Realtime Delta via knot-realtime
```

- **Transactional Outbox**: Every domain mutation and its corresponding AI dispatch intent are committed atomically. If the server restarts mid-flight, the outbox guarantees at-least-once delivery without blocking the user's write path.
- **Product Control via `SubstrateHandler`**: Each product registers one or more `SubstrateHandler` implementations to decide whether an event triggers enrichment, silent indexing, ambient nudges, or `SubstrateDecision.NoOp`.
