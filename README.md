# Knot v1.0

**Kotlin-First Full-Stack Substrate for Real-Time Social & Invisible Koog AI Agent Dispatch Apps**  
**面向实时社交与无感 Koog AI 智能体调度的 Kotlin 全栈基础设施底座**

---

## Overview / 概述

**Knot v1.0** separates **80% reusable full-stack infrastructure** (auth, offline-first SQLite sync, idempotent WebSocket realtime transport, media storage, invisible server-side Koog AI dispatch, and Material 3 Expressive adaptive UI) from **20% product strategy** (domain contracts, `SubstrateHandler` SPI, and product screens).

**Knot v1.0** 将 **80% 可复用全栈基础设施**（认证、离线优先 SQLite 同步、幂等 WebSocket 实时传输、媒体存储、服务端无感 Koog AI 调度以及 Material 3 Expressive 自适应 UI）与 **20% 产品策略**（领域契约、`SubstrateHandler` SPI 与产品界面）彻底解耦。

---

## Modules / 核心模块

| Module | Role (EN) | 职责 (ZH) |
| --- | --- | --- |
| `knot-contracts` | Shared `@Serializable` domain envelopes, sync cursors, and realtime frames | 跨端共享的序列化契约、同步游标与实时帧定义 |
| `knot-auth` | Token/session authentication (`KnotAuthService`) for Ktor & clients | 面向 Ktor 服务端与客户端的认证与会话服务 |
| `knot-sync-db` | Offline-first SQLite (`androidx-sqlite-bundled`) + outbox/cursor sync engine | 离线优先 SQLite 存储与 Outbox/游标增量同步引擎 |
| `knot-realtime` | Idempotent WebSocket fan-out, reconnect backoff, and ACK pipeline | 幂等 WebSocket 实时广播、断线重连与 ACK 管线 |
| `knot-media` | Local/object media upload, content-addressed storage, and streaming | 媒体上传、本地/对象存储与流式分发 |
| `knot-substrate-koog` | Zero-UI-intrusion Koog + DeepSeek transactional outbox AI dispatch SPI | 零 UI 侵入的 Koog + DeepSeek 事务性发件箱 AI 调度底座 |
| `knot-design-m3` | Official Material 3 Expressive tokens (`KnotTheme`) & `KnotAdaptiveScaffold` | 官方 Material 3 Expressive 主题与自适应脚手架 |
| `knot-cli` | One-click project generator (`knot create` / `knot init`) | 一键产品脚手架生成器 |

---

## Quick Start with `knot-cli` / 一键创建新产品

```bash
# Run from the knot repository / 在 knot 仓库根目录运行
./gradlew :knot-cli:run --args="create my-pulse --package com.example.mypulse --dir .."

# Or use the starter alias / 或使用默认模板别名
./gradlew :knot-cli:run --args="init --dir .."
```

Generated projects automatically wire `includeBuild("../knot")`, `product-contracts/`, `product-server/` (`SubstrateHandler` + `KnotAuthService`), and `product-app/` (`KnotTheme` + `KnotAdaptiveScaffold`).

---

## Flagship Product / 旗舰产品：`26° · 廿六度 (deg26)`

**[`26° · 廿六度 (deg26)`](https://github.com/knot-kt/deg26)** is the flagship product built on Knot v1.0 — a minimalist, low-pressure, semi-anonymous campus social Android & Ktor application powered by offline-first SQLite sync, real-time WebSocket messaging, Material 3 Expressive adaptive UI, and invisible server-side Koog AI dispatch.

---

## Documentation / 深入文档

- [Architecture Guide (`docs/ARCHITECTURE.md`)](docs/ARCHITECTURE.md) — 80/20 split, offline-first SQLite + WebSocket idempotency, and Transactional Outbox AI dispatch.
- [Product SPI Developer Guide (`docs/PRODUCT-SPI.md`)](docs/PRODUCT-SPI.md) — Step-by-step guide to building a new Knot product in minutes.
