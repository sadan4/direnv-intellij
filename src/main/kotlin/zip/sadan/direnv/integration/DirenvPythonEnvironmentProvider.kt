package zip.sadan.direnv.integration

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import com.intellij.execution.target.local.LocalTargetEnvironmentRequest
import com.intellij.execution.target.value.constant
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.SdkAdditionalData
import com.intellij.util.EnvironmentUtil
import com.jetbrains.python.run.PythonCommandLineEnvironmentProvider
import com.jetbrains.python.run.PythonExecution
import com.jetbrains.python.run.PythonRunParams
import com.jetbrains.python.run.target.HelpersAwareTargetEnvironmentRequest
import com.jetbrains.python.run.target.PythonCommandLineTargetEnvironmentProvider
import com.jetbrains.python.sdk.PythonSdkUtil
import zip.sadan.direnv.DirenvService
import java.util.function.Function

private const val PYTHONPATH = "PYTHONPATH"

/**
 * Applies the environment to Python run configurations, tests and consoles.
 *
 * If the interpreter is a virtual environment, the IDE activates it after this and overwrites the PATH.
 */
internal class DirenvPythonEnvironmentProvider : PythonCommandLineTargetEnvironmentProvider {
    override fun extendTargetEnvironment(
        project: Project,
        helpersAwareTargetRequest: HelpersAwareTargetEnvironmentRequest,
        pythonExecution: PythonExecution,
        runParams: PythonRunParams,
    ) {
        // the environment of this machine makes no sense in a container or on another host
        val request = helpersAwareTargetRequest.targetEnvironmentRequest as? LocalTargetEnvironmentRequest ?: return
        val changes = DirenvService.getInstance(project).awaitChanges()
        val parent = EnvironmentUtil.getEnvironmentMap()
        val environment = pythonExecution.envs

        // This already has the source roots of the project.
        environment[PYTHONPATH]?.let { current ->
            if (PYTHONPATH !in changes.variables || PYTHONPATH in runParams.envs) return@let
            environment[PYTHONPATH] = Function { target ->
                replaceInheritedPath(current.apply(target), parent[PYTHONPATH], changes.variables[PYTHONPATH])
            }
        }

        // Python processes get the parent environment even if the run configuration says otherwise.
        val merged = changes.merge(ProcessEnvironment(emptyMap(), true), parent)
        for ((name, value) in merged.variables) environment.putIfAbsent(name, constant(value))
        if (!merged.passParent) request.setParentEnvironmentType(ParentEnvironmentType.NONE)
    }
}

/**
 * Applies the environment to programs that the debugpy debugger starts, the default since PyCharm 2026.3.
 *
 * It passes the complete environment here, including the one it inherits.
 */
internal class DirenvPythonDebuggerEnvironmentProvider : PythonCommandLineEnvironmentProvider {
    override fun extendEnvironment(
        project: Project,
        data: SdkAdditionalData?,
        cmdLine: GeneralCommandLine,
        runParams: PythonRunParams,
    ) {
        // the environment of this machine makes no sense in a container or on another host
        if (PythonSdkUtil.isRemote(runParams.sdk)) return
        val parent = EnvironmentUtil.getEnvironmentMap()
        val environment = cmdLine.environment
        for ((name, value) in DirenvService.getInstance(project).awaitChanges().variables) {
            val current = environment[name]
            when {
                name in runParams.envs -> continue
                current != null && (name == "PATH" || name == PYTHONPATH) ->
                    environment[name] = replaceInheritedPath(current, parent[name], value)
                // set by the IDE or an environment file
                current != null && current != parent[name] -> continue
                value != null -> environment[name] = value
                // removing it here has no effect
                current != null -> environment[name] = ""
            }
        }
    }
}
