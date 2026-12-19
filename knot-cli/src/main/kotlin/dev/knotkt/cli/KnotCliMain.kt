package dev.knotkt.cli

import java.io.PrintStream
import java.nio.file.Path
import kotlin.system.exitProcess

private const val KNOT_CLI_VERSION = "1.0.0"

/**
 * Parsed CLI command representation for `knot`.
 */
sealed interface CliCommand {
    data object Help : CliCommand
    data object Version : CliCommand
    data class Create(val config: ScaffoldConfig) : CliCommand
}

/**
 * Parses `knot` CLI arguments into a strongly typed [CliCommand].
 *
 * Supported forms:
 * - `knot create <product-name> [--package <pkg>] [--strategy <preset>] [--dir <output-parent>] [--force]`
 * - `knot init [--package <pkg>] [--strategy <preset>] [--dir <output-parent>] [--force]`
 * - `knot --help | -h | help`
 * - `knot --version | -v`
 */
fun parseCliArgs(args: Array<String>): CliCommand {
    if (args.isEmpty()) return CliCommand.Help

    return when (val cmd = args[0]) {
        "-h", "--help", "help" -> CliCommand.Help
        "-v", "--version", "version" -> CliCommand.Version
        "create" -> parseCreateArgs(args.drop(1), defaultName = null)
        "init" -> parseCreateArgs(args.drop(1), defaultName = "knot-starter")
        else -> throw IllegalArgumentException("Unknown command '$cmd'. Run 'knot --help' for usage.")
    }
}

private fun parseCreateArgs(tokens: List<String>, defaultName: String?): CliCommand.Create {
    var productName: String? = defaultName
    var packageName: String? = null
    var strategy: StrategyPreset = StrategyPreset.SOCIAL_AI
    var outputDir: Path = Path.of(".")
    var force = false

    var i = 0
    while (i < tokens.size) {
        when (val token = tokens[i]) {
            "-h", "--help" -> throw IllegalArgumentException("Help requested")
            "--force", "-f" -> {
                force = true
                i++
            }
            "--package", "-p" -> {
                val value = tokens.getOrNull(i + 1)
                    ?: throw IllegalArgumentException("Missing value for $token")
                packageName = value
                i += 2
            }
            "--strategy", "-s" -> {
                val value = tokens.getOrNull(i + 1)
                    ?: throw IllegalArgumentException("Missing value for $token")
                strategy = StrategyPreset.fromId(value)
                i += 2
            }
            "--dir", "-d" -> {
                val value = tokens.getOrNull(i + 1)
                    ?: throw IllegalArgumentException("Missing value for $token")
                outputDir = Path.of(value)
                i += 2
            }
            else -> {
                if (token.startsWith("-")) {
                    throw IllegalArgumentException("Unknown option '$token'")
                }
                if (productName == null || (defaultName != null && productName == defaultName)) {
                    productName = token
                    i++
                } else {
                    throw IllegalArgumentException("Unexpected positional argument '$token'")
                }
            }
        }
    }

    val resolvedName = productName
        ?: throw IllegalArgumentException("Missing <product-name>. Usage: knot create <product-name> [options]")

    val config = ScaffoldConfig(
        productName = resolvedName,
        packageName = packageName ?: ScaffoldConfig.defaultPackageFor(resolvedName),
        strategy = strategy,
        outputParentDir = outputDir,
        force = force
    )
    return CliCommand.Create(config)
}

/**
 * Executes the CLI command and returns a process exit code (0 on success, 1 on failure).
 */
fun runKnotCli(
    args: Array<String>,
    out: PrintStream = System.out,
    err: PrintStream = System.err
): Int {
    return try {
        when (val command = parseCliArgs(args)) {
            CliCommand.Help -> {
                out.println(usageText())
                0
            }
            CliCommand.Version -> {
                out.println("knot-cli $KNOT_CLI_VERSION")
                0
            }
            is CliCommand.Create -> {
                val result = ProductScaffoldGenerator.generate(command.config)
                out.println("Created Knot product '${result.productName}' (${result.strategy.id}) at ${result.targetDir}")
                out.println("Package: ${result.packageName}")
                out.println("Generated ${result.generatedFiles.size} files.")
                0
            }
        }
    } catch (e: IllegalArgumentException) {
        if (e.message == "Help requested") {
            out.println(usageText())
            0
        } else {
            err.println("Error: ${e.message}")
            err.println(usageText())
            1
        }
    } catch (e: IllegalStateException) {
        err.println("Error: ${e.message}")
        1
    }
}

private fun usageText(): String = """
    Knot CLI v$KNOT_CLI_VERSION — Scaffold a Knot Product Strategy project

    Usage:
      knot create <product-name> [--package <pkg>] [--strategy <preset>] [--dir <output-parent>] [--force]
      knot init [--package <pkg>] [--strategy <preset>] [--dir <output-parent>] [--force]
      knot --help | -h
      knot --version | -v

    Options:
      --package, -p   Base Kotlin package (default: dev.knotkt.<product>)
      --strategy, -s  Strategy preset: social-ai (default), minimal, local-first
      --dir, -d       Parent output directory (default: .)
      --force, -f     Allow generating into a non-empty target directory
""".trimIndent()

fun main(args: Array<String>) {
    val exitCode = runKnotCli(args)
    if (exitCode != 0) {
        exitProcess(exitCode)
    }
}
