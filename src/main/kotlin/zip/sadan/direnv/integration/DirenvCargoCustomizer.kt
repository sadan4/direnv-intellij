package zip.sadan.direnv.integration

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import com.intellij.execution.process.CommandLineEnvCustomizer
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.platform.eel.provider.LocalEelDescriptor
import com.intellij.platform.eel.provider.getEelDescriptor
import zip.sadan.direnv.DirenvService
import java.nio.file.Path

/**
 * Applies the environment to Cargo and the other Rust tools, whatever the IDE runs them for:
 * run configurations, builds, tests, loading the project and checking the code.
 *
 * The extension point of the Rust plugin only covers programs that run without Cargo.
 */
internal class DirenvCargoCustomizer : CommandLineEnvCustomizer {
    /** The IDE calls this for every process it starts, with the complete environment in [environment]. */
    override fun customizeEnv(commandLine: GeneralCommandLine, environment: MutableMap<String, String>) {
        if (!isRustTool(commandLine.exePath)) return
        val directory = commandLine.workingDirectory?.toAbsolutePath()?.normalize() ?: return
        // the environment of this machine makes no sense in a container or in WSL
        if (directory.getEelDescriptor() != LocalEelDescriptor) return
        val project = findProject(directory) ?: return

        val changes = DirenvService.getInstance(project).awaitChanges()
        val parent = commandLine.parentEnvironment
        val passParent = commandLine.parentEnvironmentType != ParentEnvironmentType.NONE
        val own = changes.applyToPath(commandLine.environment, parent)
        environment.putAll(changes.merge(ProcessEnvironment(own, passParent), parent).variables)
        environment.keys.removeAll { it in changes.variables && changes.variables[it] == null && it !in own }
    }

    /** The command line doesn't tell which project it is for. */
    private fun findProject(directory: Path): Project? = ProjectManager.getInstance().openProjects
        .mapNotNull { project -> project.basePath?.let { project to Path.of(it) } }
        .filter { (_, root) -> directory.startsWith(root) }
        .maxByOrNull { (_, root) -> root.nameCount }
        ?.first

    private fun isRustTool(executable: String): Boolean =
        executable.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe") in RUST_TOOLS

    private companion object {
        val RUST_TOOLS = setOf("cargo", "cross", "rustc", "rustfmt", "rustup", "wasm-pack")
    }
}
