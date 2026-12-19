package dev.knotkt.cli

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

/**
 * Supported product strategy presets for scaffolding a new Knot application.
 */
enum class StrategyPreset(val id: String, val description: String) {
    SOCIAL_AI("social-ai", "Real-time social + invisible Koog AI agent substrate (full stack)"),
    MINIMAL("minimal", "Minimal Knot contracts + server + Compose M3 Expressive shell"),
    LOCAL_FIRST("local-first", "Offline-first SQLite sync + WebSocket realtime starter");

    companion object {
        fun fromId(raw: String): StrategyPreset =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) }
                ?: throw IllegalArgumentException(
                    "Unknown strategy preset '$raw'. Supported presets: ${entries.joinToString { it.id }}"
                )
    }
}

/**
 * Configuration for generating a Knot Product Strategy starter project.
 */
data class ScaffoldConfig(
    val productName: String,
    val packageName: String = defaultPackageFor(productName),
    val strategy: StrategyPreset = StrategyPreset.SOCIAL_AI,
    val outputParentDir: Path = Path.of("."),
    val force: Boolean = false
) {
    companion object {
        val PRODUCT_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9-]{1,40}$")
        val PACKAGE_NAME_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")

        fun defaultPackageFor(productName: String): String {
            val sanitized = productName.lowercase().replace("-", "").ifEmpty { "starter" }
            return "dev.knotkt.$sanitized"
        }
    }
}

/**
 * Result of a successful scaffold generation.
 */
data class ScaffoldResult(
    val targetDir: Path,
    val productName: String,
    val packageName: String,
    val strategy: StrategyPreset,
    val generatedFiles: List<Path>
)

/**
 * Generates a self-documented Knot Product Strategy starter skeleton.
 */
object ProductScaffoldGenerator {

    fun validate(config: ScaffoldConfig) {
        if (!ScaffoldConfig.PRODUCT_NAME_REGEX.matches(config.productName)) {
            throw IllegalArgumentException(
                "Invalid product name '${config.productName}'. Must match ${ScaffoldConfig.PRODUCT_NAME_REGEX.pattern} (2-41 chars, start with a letter, letters/digits/hyphens only)."
            )
        }
        if (!ScaffoldConfig.PACKAGE_NAME_REGEX.matches(config.packageName)) {
            throw IllegalArgumentException(
                "Invalid package name '${config.packageName}'. Must match ${ScaffoldConfig.PACKAGE_NAME_REGEX.pattern} (lowercase dot-separated segments, at least 2 segments)."
            )
        }
    }

    fun generate(config: ScaffoldConfig): ScaffoldResult {
        validate(config)

        val targetDir = config.outputParentDir.toAbsolutePath().normalize().resolve(config.productName)
        if (targetDir.exists()) {
            if (!targetDir.isDirectory()) {
                throw IllegalStateException("Target path '$targetDir' exists and is not a directory.")
            }
            val entries = targetDir.listDirectoryEntries()
            if (entries.isNotEmpty() && !config.force) {
                throw IllegalStateException(
                    "Target directory '$targetDir' is not empty. Pass --force to overwrite."
                )
            }
        }

        targetDir.createDirectories()

        val generated = mutableListOf<Path>()
        val pkgPath = config.packageName.replace('.', '/')
        val pascalName = toPascalCase(config.productName)

        fun emit(relativePath: String, content: String) {
            val file = targetDir.resolve(relativePath)
            Files.createDirectories(file.parent)
            file.writeText(content)
            generated.add(file)
        }

        emit("settings.gradle.kts", renderSettingsGradle(config.productName))
        emit("build.gradle.kts", renderRootBuildGradle())
        emit("gradle.properties", renderGradleProperties())
        emit("README.md", renderReadme(config, pascalName))

        // product-contracts
        emit("product-contracts/build.gradle.kts", renderContractsBuildGradle())
        emit(
            "product-contracts/src/commonMain/kotlin/$pkgPath/contracts/${pascalName}Contracts.kt",
            renderContractsSource(config, pascalName)
        )

        // product-server
        emit("product-server/build.gradle.kts", renderServerBuildGradle(config, pascalName))
        emit(
            "product-server/src/main/kotlin/$pkgPath/server/${pascalName}SubstrateHandler.kt",
            renderServerHandlerSource(config, pascalName)
        )
        emit(
            "product-server/src/main/kotlin/$pkgPath/server/${pascalName}ServerMain.kt",
            renderServerMainSource(config, pascalName)
        )

        // product-app
        emit("product-app/build.gradle.kts", renderAppBuildGradle(config.packageName))
        emit(
            "product-app/src/commonMain/kotlin/$pkgPath/app/${pascalName}App.kt",
            renderAppSource(config, pascalName)
        )

        return ScaffoldResult(
            targetDir = targetDir,
            productName = config.productName,
            packageName = config.packageName,
            strategy = config.strategy,
            generatedFiles = generated
        )
    }

    private fun toPascalCase(kebabOrMixed: String): String =
        kebabOrMixed.split('-')
            .filter { it.isNotBlank() }
            .joinToString("") { part ->
                part.replaceFirstChar { ch -> ch.uppercaseChar() }
            }

    private fun renderSettingsGradle(productName: String): String = """
        pluginManagement {
            repositories {
                google()
                mavenCentral()
                gradlePluginPortal()
            }
        }

        dependencyResolutionManagement {
            repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
            repositories {
                google()
                mavenCentral()
            }
        }

        rootProject.name = "$productName"

        if (file("../knot").exists()) {
            includeBuild("../knot")
        }

        include(":product-contracts")
        include(":product-server")
        include(":product-app")
    """.trimIndent() + "\n"

    private fun renderRootBuildGradle(): String = """
        plugins {
            kotlin("multiplatform") version "2.3.21" apply false
            kotlin("jvm") version "2.3.21" apply false
            kotlin("plugin.serialization") version "2.3.21" apply false
            kotlin("plugin.compose") version "2.3.21" apply false
            id("org.jetbrains.compose") version "1.10.3" apply false
        }
    """.trimIndent() + "\n"

    private fun renderGradleProperties(): String = """
        org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
        kotlin.code.style=official
        org.gradle.parallel=true
    """.trimIndent() + "\n"

    private fun renderReadme(config: ScaffoldConfig, pascalName: String): String = """
        # ${config.productName}

        Generated by **Knot CLI** (`strategy = ${config.strategy.id}`, `package = ${config.packageName}`).

        ## Architecture (80% Knot Infrastructure + 20% Product Strategy)

        - `product-contracts/`: Shared `@Serializable` domain contracts and event payloads.
        - `product-server/`: Ktor server wiring `KnotAuthService` and `${pascalName}SubstrateHandler` (`SubstrateHandler` SPI).
        - `product-app/`: Compose Multiplatform UI built on `KnotTheme` and `KnotAdaptiveScaffold` (Material 3 Expressive).

        ## Quick Start

        ```bash
        # Run server
        ./gradlew :product-server:run

        # Build all modules
        ./gradlew build
        ```
    """.trimIndent() + "\n"

    private fun renderContractsBuildGradle(): String = """
        plugins {
            kotlin("multiplatform")
            kotlin("plugin.serialization")
        }

        kotlin {
            jvm()
            sourceSets {
                commonMain.dependencies {
                    implementation("dev.knotkt:knot-contracts:1.0.0")
                    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
                }
            }
        }
    """.trimIndent() + "\n"

    private fun renderContractsSource(config: ScaffoldConfig, pascalName: String): String = """
        package ${config.packageName}.contracts

        import kotlinx.serialization.Serializable

        /**
         * Product-specific domain constants and payloads for ${config.productName}.
         * Strategy preset: ${config.strategy.id}
         */
        object ${pascalName}Contracts {
            const val PRODUCT_ID: String = "${config.productName}"
            const val STRATEGY_PRESET: String = "${config.strategy.id}"
        }

        @Serializable
        data class ${pascalName}PulsePayload(
            val id: String,
            val authorId: String,
            val text: String,
            val createdAtEpochMs: Long
        )
    """.trimIndent() + "\n"

    private fun renderServerBuildGradle(config: ScaffoldConfig, pascalName: String): String = """
        plugins {
            kotlin("jvm")
            kotlin("plugin.serialization")
            application
        }

        application {
            mainClass.set("${config.packageName}.server.${pascalName}ServerMainKt")
        }

        dependencies {
            implementation(project(":product-contracts"))
            implementation("dev.knotkt:knot-contracts:1.0.0")
            implementation("dev.knotkt:knot-auth:1.0.0")
            implementation("dev.knotkt:knot-sync-db:1.0.0")
            implementation("dev.knotkt:knot-realtime:1.0.0")
            implementation("dev.knotkt:knot-substrate-koog:1.0.0")
            implementation("io.ktor:ktor-server-core-jvm:3.6.0")
            implementation("io.ktor:ktor-server-netty-jvm:3.6.0")
            implementation("io.ktor:ktor-server-content-negotiation-jvm:3.6.0")
            implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.0")
        }
    """.trimIndent() + "\n"

    private fun renderServerHandlerSource(config: ScaffoldConfig, pascalName: String): String = """
        package ${config.packageName}.server

        import dev.knotkt.substrate.koog.SubstrateContext
        import dev.knotkt.substrate.koog.SubstrateDecision
        import dev.knotkt.substrate.koog.SubstrateHandler

        /**
         * Product Strategy SPI implementation for ${config.productName}.
         * Intercepts domain events from the Knot transactional outbox without intruding on client UI.
         */
        class ${pascalName}SubstrateHandler : SubstrateHandler {
            override val name: String = "${config.productName}-substrate"

            override suspend fun handle(context: SubstrateContext): SubstrateDecision {
                // Implement product-specific invisible Koog agent dispatch or enrichment here.
                return SubstrateDecision.NoOp
            }
        }
    """.trimIndent() + "\n"

    private fun renderServerMainSource(config: ScaffoldConfig, pascalName: String): String = """
        package ${config.packageName}.server

        import dev.knotkt.auth.KnotAuthService
        import io.ktor.serialization.kotlinx.json.json
        import io.ktor.server.application.install
        import io.ktor.server.engine.embeddedServer
        import io.ktor.server.netty.Netty
        import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
        import io.ktor.server.response.respondText
        import io.ktor.server.routing.get
        import io.ktor.server.routing.routing

        fun main() {
            val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
            val authService = KnotAuthService()
            val substrateHandler = ${pascalName}SubstrateHandler()

            embeddedServer(Netty, port = port) {
                install(ContentNegotiation) { json() }
                routing {
                    get("/health") {
                        call.respondText("OK:${'$'}{substrateHandler.name}:${'$'}{authService.javaClass.simpleName}")
                    }
                }
            }.start(wait = true)
        }
    """.trimIndent() + "\n"

    private fun renderAppBuildGradle(packageName: String): String = """
        plugins {
            kotlin("multiplatform")
            kotlin("plugin.compose")
            id("org.jetbrains.compose")
        }

        kotlin {
            jvm()
            sourceSets {
                commonMain.dependencies {
                    implementation(project(":product-contracts"))
                    implementation("dev.knotkt:knot-design-m3:1.0.0")
                    implementation(compose.runtime)
                    implementation(compose.foundation)
                    implementation(compose.material3)
                }
            }
        }
    """.trimIndent() + "\n"

    private fun renderAppSource(config: ScaffoldConfig, pascalName: String): String = """
        package ${config.packageName}.app

        import androidx.compose.foundation.layout.Box
        import androidx.compose.foundation.layout.fillMaxSize
        import androidx.compose.foundation.layout.padding
        import androidx.compose.material3.MaterialTheme
        import androidx.compose.material3.Text
        import androidx.compose.runtime.Composable
        import androidx.compose.ui.Alignment
        import androidx.compose.ui.Modifier
        import androidx.compose.ui.unit.dp
        import dev.knotkt.design.m3.KnotAdaptiveScaffold
        import dev.knotkt.design.m3.KnotTheme

        /**
         * Root Compose Multiplatform entry point for ${config.productName}.
         * Uses KnotTheme + KnotAdaptiveScaffold for Material 3 Expressive adaptive layout.
         */
        @Composable
        fun ${pascalName}App() {
            KnotTheme {
                KnotAdaptiveScaffold(
                    title = "${config.productName}"
                ) { paddingValues ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Welcome to ${config.productName} (${config.strategy.id})",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                }
            }
        }
    """.trimIndent() + "\n"
}
