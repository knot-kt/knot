# Knot Product SPI Developer Guide

Build a new full-stack Knot product in minutes by composing the 80% Knot infrastructure with your 20% product strategy.

---

## Step 1: Scaffold with `knot-cli`

From the `knot` repository root:

```bash
./gradlew :knot-cli:run --args="create aurora-pulse --package com.example.aurora --strategy social-ai --dir .."
```

This generates a multi-module Gradle build in `../aurora-pulse` with `includeBuild("../knot")` already configured:

- `product-contracts/` — Shared `@Serializable` models
- `product-server/` — Ktor Netty server + `KnotAuthService` + `SubstrateHandler`
- `product-app/` — Compose Multiplatform UI with `KnotTheme` + `KnotAdaptiveScaffold`

To overwrite an existing non-empty directory, pass `--force`.

---

## Step 2: Define Domain Contracts (`product-contracts`)

Keep product payloads `@Serializable` and lightweight so they can be shared across server, Android, and desktop/iOS targets:

```kotlin
@Serializable
data class AuroraPulsePayload(
    val id: String,
    val authorId: String,
    val text: String,
    val createdAtEpochMs: Long
)
```

---

## Step 3: Implement `SubstrateHandler` (`product-server`)

Hook into Knot's invisible Koog + DeepSeek transactional outbox by implementing `SubstrateHandler`:

```kotlin
class AuroraPulseSubstrateHandler : SubstrateHandler {
    override val name: String = "aurora-pulse-substrate"

    override suspend fun handle(context: SubstrateContext): SubstrateDecision {
        // Inspect context, optionally invoke a Koog agent, and return a SubstrateDecision
        return SubstrateDecision.NoOp
    }
}
```

Wire `KnotAuthService` and your handler in `AuroraPulseServerMain.kt`, then run:

```bash
./gradlew :product-server:run
```

---

## Step 4: Compose Adaptive M3 Expressive UI (`product-app`)

Wrap your root composable in `KnotTheme` and `KnotAdaptiveScaffold` to automatically get Material 3 Expressive tonal surfaces, dynamic color support, and responsive navigation (bottom bar on compact screens, navigation rail on medium/expanded screens):

```kotlin
@Composable
fun AuroraPulseApp() {
    KnotTheme {
        KnotAdaptiveScaffold(title = "aurora-pulse") { paddingValues ->
            // Render your product screens with paddingValues respected
        }
    }
}
```

---

## Step 5: Verify & Iterate

```bash
./gradlew build
```

For a complete production reference, inspect the flagship product **`26° (deg26)`** in `../deg26`.
