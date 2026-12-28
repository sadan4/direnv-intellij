package io.github.sadan4.direnv

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import com.intellij.execution.process.CapturingProcessAdapter
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessOutput
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.EnvironmentUtil
import com.intellij.util.io.BaseOutputReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Path

class DirenvNotFoundException(executable: String) : ExecutionException("$executable: command not found")

/** Runs the direnv executable. */
class DirenvCli(
    private val executable: String,
    private val extraEnvironment: Map<String, String> = emptyMap(),
    private val baseEnvironment: Map<String, String> = EnvironmentUtil.getEnvironmentMap(),
) {
    /** Evaluates the .envrc for [directory], which only happens if the user has allowed it. */
    suspend fun export(directory: Path): ExportResult {
        val output = run(directory, listOf("export", "json"))
        return DirenvOutput.parseExport(output.exitCode, output.stdout, output.stderr, baseEnvironment)
    }

    /**
     * Finds the .envrc for [directory] without evaluating it.
     *
     * This doesn't use `direnv edit` the way the VS Code extension does,
     * because that command can also allow the file it was asked to edit.
     */
    suspend fun status(directory: Path): DirenvStatus =
        DirenvOutput.parseStatus(runChecked(directory, listOf("status", "--json")).stdout)

    /** Must only be called in response to the user asking to allow [envrc]. */
    suspend fun allow(envrc: Path, requiredFiles: List<String> = emptyList()) {
        val environment = when {
            requiredFiles.isEmpty() -> emptyMap()
            else -> mapOf(DirenvOutput.REQUIRED to requiredFiles.joinToString(":"))
        }
        runChecked(envrc.parent, listOf("allow", envrc.toString()), environment)
    }

    suspend fun deny(envrc: Path) {
        runChecked(envrc.parent, listOf("deny", envrc.toString()))
    }

    private suspend fun runChecked(
        directory: Path,
        arguments: List<String>,
        environment: Map<String, String> = emptyMap(),
    ): ProcessOutput {
        val output = run(directory, arguments, environment)
        if (output.exitCode != 0) {
            val message = DirenvOutput.stripAnsi(output.stderr).trim().removePrefix("direnv: error ")
            throw ExecutionException(message.ifEmpty { "direnv exited with code ${output.exitCode}" })
        }
        return output
    }

    private suspend fun run(
        directory: Path,
        arguments: List<String>,
        environment: Map<String, String> = emptyMap(),
    ): ProcessOutput = withContext(Dispatchers.IO) {
        val commandLine = GeneralCommandLine(listOf(findExecutable()) + arguments)
            .withWorkingDirectory(directory)
            .withParentEnvironmentType(ParentEnvironmentType.NONE)
            .withEnvironment(baseEnvironment + ("TERM" to "dumb") + extraEnvironment + environment)
            .withCharset(Charsets.UTF_8)
        val handler = object : OSProcessHandler(commandLine) {
            override fun readerOptions() = BaseOutputReader.Options.forMostlySilentProcess()
        }
        val finished = CompletableDeferred<ProcessOutput>()
        handler.addProcessListener(object : CapturingProcessAdapter() {
            override fun processTerminated(event: ProcessEvent) {
                super.processTerminated(event)
                finished.complete(output)
            }
        })
        handler.startNotify()
        handler.processInput.close()
        try {
            finished.await()
        } finally {
            if (!handler.isProcessTerminated) handler.destroyProcess()
        }
    }

    private fun findExecutable(): String {
        val names = when {
            SystemInfo.isWindows && !executable.endsWith(".exe", ignoreCase = true) -> listOf("$executable.exe", executable)
            else -> listOf(executable)
        }
        val directories = when {
            executable.contains('/') || executable.contains(File.separatorChar) -> listOf("")
            // the environment map of the platform ignores case on Windows, where this is called "Path"
            else -> baseEnvironment["PATH"].orEmpty().split(File.pathSeparatorChar).filter(String::isNotEmpty)
        }
        return directories.asSequence()
            .flatMap { directory -> names.asSequence().map { File(directory.ifEmpty { null }, it) } }
            .firstOrNull { it.isFile && it.canExecute() }
            ?.path
            ?: throw DirenvNotFoundException(executable)
    }
}
