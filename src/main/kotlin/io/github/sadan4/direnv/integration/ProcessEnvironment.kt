package io.github.sadan4.direnv.integration

import io.github.sadan4.direnv.EnvironmentChanges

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
