package dev.knotkt.cli

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class ProductScaffoldGeneratorTest {

    @Test
    fun `parseCliArgs parses create command with all options`() {
        val cmd = parseCliArgs(
            arrayOf(
                "create",
                "aurora-chat",
                "--package", "com.example.aurora",
                "--strategy", "minimal",
                "--dir", "/tmp/out",
                "--force"
            )
        )

        val create = cmd.shouldBeInstanceOf<CliCommand.Create>()
        create.config.productName shouldBe "aurora-chat"
        create.config.packageName shouldBe "com.example.aurora"
        create.config.strategy shouldBe StrategyPreset.MINIMAL
        create.config.outputParentDir shouldBe Path.of("/tmp/out")
        create.config.force shouldBe true
    }

    @Test
    fun `parseCliArgs treats init as alias for create knot-starter`() {
        val cmd = parseCliArgs(arrayOf("init", "--strategy", "local-first"))
        val create = cmd.shouldBeInstanceOf<CliCommand.Create>()
        create.config.productName shouldBe "knot-starter"
        create.config.packageName shouldBe "dev.knotkt.knotstarter"
        create.config.strategy shouldBe StrategyPreset.LOCAL_FIRST
    }

    @Test
    fun `parseCliArgs rejects unknown command and missing product name`() {
        shouldThrow<IllegalArgumentException> {
            parseCliArgs(arrayOf("destroy", "foo"))
        }
        shouldThrow<IllegalArgumentException> {
            parseCliArgs(arrayOf("create"))
        }
        shouldThrow<IllegalArgumentException> {
            parseCliArgs(arrayOf("create", "my-app", "--unknown-flag"))
        }
    }

    @Test
    fun `validate rejects invalid product names and invalid package names`(@TempDir tempDir: Path) {
        val invalidProductNames = listOf("a", "1app", "bad_name", "bad space", "a".repeat(42))
        for (badName in invalidProductNames) {
            shouldThrow<IllegalArgumentException> {
                ProductScaffoldGenerator.generate(
                    ScaffoldConfig(
                        productName = badName,
                        packageName = "dev.knotkt.valid",
                        outputParentDir = tempDir
                    )
                )
            }
        }

        val invalidPackages = listOf("single", "Dev.knotkt.app", "dev.1app", "dev.knotkt.", ".dev.knotkt")
        for (badPkg in invalidPackages) {
            shouldThrow<IllegalArgumentException> {
                ProductScaffoldGenerator.generate(
                    ScaffoldConfig(
                        productName = "valid-app",
                        packageName = badPkg,
                        outputParentDir = tempDir
                    )
                )
            }
        }
    }

    @Test
    fun `generate refuses non-empty target directory unless force is true`(@TempDir tempDir: Path) {
        val target = tempDir.resolve("pulse-app")
        target.createDirectories()
        target.resolve("existing.txt").writeText("keep me")

        val config = ScaffoldConfig(
            productName = "pulse-app",
            packageName = "dev.knotkt.pulseapp",
            outputParentDir = tempDir,
            force = false
        )

        shouldThrow<IllegalStateException> {
            ProductScaffoldGenerator.generate(config)
        }

        val forcedResult = ProductScaffoldGenerator.generate(config.copy(force = true))
        forcedResult.targetDir.resolve("settings.gradle.kts").exists().shouldBeTrue()
    }

    @Test
    fun `generate creates complete Knot Product Strategy starter tree`(@TempDir tempDir: Path) {
        val outBytes = ByteArrayOutputStream()
        val errBytes = ByteArrayOutputStream()

        val exitCode = runKnotCli(
            args = arrayOf(
                "create",
                "sky-pulse",
                "--package", "io.acme.skypulse",
                "--strategy", "social-ai",
                "--dir", tempDir.toString()
            ),
            out = PrintStream(outBytes),
            err = PrintStream(errBytes)
        )

        exitCode shouldBe 0
        errBytes.toString() shouldBe ""
        outBytes.toString() shouldContain "Created Knot product 'sky-pulse'"

        val root = tempDir.resolve("sky-pulse")
        val expectedFiles = listOf(
            "settings.gradle.kts",
            "build.gradle.kts",
            "gradle.properties",
            "README.md",
            "product-contracts/build.gradle.kts",
            "product-contracts/src/commonMain/kotlin/io/acme/skypulse/contracts/SkyPulseContracts.kt",
            "product-server/build.gradle.kts",
            "product-server/src/main/kotlin/io/acme/skypulse/server/SkyPulseSubstrateHandler.kt",
            "product-server/src/main/kotlin/io/acme/skypulse/server/SkyPulseServerMain.kt",
            "product-app/build.gradle.kts",
            "product-app/src/commonMain/kotlin/io/acme/skypulse/app/SkyPulseApp.kt"
        )

        expectedFiles.shouldHaveAtLeastSize(11)
        for (rel in expectedFiles) {
            val file = root.resolve(rel)
            file.exists().shouldBeTrue()
        }

        root.resolve("settings.gradle.kts").readText() shouldContain """includeBuild("../knot")"""
        root.resolve("product-server/src/main/kotlin/io/acme/skypulse/server/SkyPulseSubstrateHandler.kt")
            .readText() shouldContain "SubstrateHandler"
        root.resolve("product-server/src/main/kotlin/io/acme/skypulse/server/SkyPulseServerMain.kt")
            .readText() shouldContain "KnotAuthService"
        root.resolve("product-app/src/commonMain/kotlin/io/acme/skypulse/app/SkyPulseApp.kt")
            .readText() shouldContain "KnotAdaptiveScaffold"
        root.resolve("product-app/src/commonMain/kotlin/io/acme/skypulse/app/SkyPulseApp.kt")
            .readText() shouldContain "KnotTheme"
    }
}
