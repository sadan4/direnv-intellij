package zip.sadan.direnv.integration

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import zip.sadan.direnv.EnvironmentChanges
import java.io.File

private const val PATH = "PATH"

/** The environment settings of a process: its own variables, and whether it also gets those of the IDE. */
internal data class ProcessEnvironment(val variables: Map<String, String>, val passParent: Boolean)

/**
 * Adds direnv's changes to a process, except where the user configured a variable for that process explicitly.
 *
 * Processes can't be told to leave out one variable of the parent environment.
 * If direnv unsets any, the result carries all the others itself instead of passing on the parent environment.
 */
internal fun EnvironmentChanges.merge(process: ProcessEnvironment, parent: Map<String, String>): ProcessEnvironment {
    val unsets = variables.any { (name, value) -> value == null && name in parent }
    val result = LinkedHashMap<String, String>()
    if (process.passParent && unsets) result.putAll(parent)
    applyTo(result)
    result.putAll(process.variables)
    return ProcessEnvironment(result, process.passParent && !unsets)
}

/** Adds direnv's changes to a command line the same way. */
internal fun EnvironmentChanges.mergeInto(commandLine: GeneralCommandLine) {
    val passParent = commandLine.parentEnvironmentType != ParentEnvironmentType.NONE
    val merged = merge(ProcessEnvironment(commandLine.environment, passParent), commandLine.parentEnvironment)
    commandLine.environment.putAll(merged.variables)
    if (!merged.passParent) commandLine.withParentEnvironmentType(ParentEnvironmentType.NONE)
}

/**
 * Uses direnv's `PATH` where the IDE put directories in front of the inherited one, like that of the Rust toolchain.
 *
 * A `PATH` that doesn't build on the inherited one stays as it is.
 */
internal fun EnvironmentChanges.applyToPath(
    variables: Map<String, String>,
    parent: Map<String, String>,
): Map<String, String> {
    val inherited = parent[PATH]
    val current = variables[PATH]
    val direnv = this.variables[PATH]
    if (inherited.isNullOrEmpty() || current == null || direnv == null || !current.endsWith(inherited)) return variables
    return variables + (PATH to current.removeSuffix(inherited) + direnv)
}

/**
 * Puts direnv's value of a path variable in place of the [inherited] one that the IDE built [current] from.
 *
 * The IDE adds directories to such variables, like the one of the virtual environment, and those have to stay.
 */
internal fun replaceInheritedPath(current: String, inherited: String?, direnv: String?): String {
    val old = inherited.pathEntries().toSet()
    val (before, rest) = current.pathEntries().let { entries ->
        val index = entries.indexOfFirst { it in old }
        if (index < 0) entries to emptyList() else entries.take(index) to entries.drop(index)
    }
    return (before + direnv.pathEntries() + rest.filter { it !in old }).distinct().joinToString(File.pathSeparator)
}

private fun String?.pathEntries(): List<String> = orEmpty().split(File.pathSeparatorChar).filter { it.isNotEmpty() }
