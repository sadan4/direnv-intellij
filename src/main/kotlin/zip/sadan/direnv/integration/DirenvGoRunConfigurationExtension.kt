package zip.sadan.direnv.integration

import com.goide.execution.GoRunConfigurationBase
import com.goide.execution.GoRunningState
import com.goide.execution.extension.GoRunConfigurationExtension
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RunnerSettings
import com.intellij.execution.target.TargetedCommandLineBuilder
import com.intellij.execution.target.local.LocalTargetEnvironmentRequest
import com.intellij.execution.target.value.TargetValue
import com.intellij.util.EnvironmentUtil
import zip.sadan.direnv.DirenvService

/** Applies the environment to Go run configurations and tests, both when building and when running. */
internal class DirenvGoRunConfigurationExtension : GoRunConfigurationExtension() {
    override fun isApplicableFor(configuration: GoRunConfigurationBase<*>): Boolean = true

    override fun isEnabledFor(configuration: GoRunConfigurationBase<*>, runnerSettings: RunnerSettings?): Boolean = true

    /** The IDE applies the variables of the run configuration after this, so they take precedence. */
    override fun patchCommandLine(
        configuration: GoRunConfigurationBase<*>,
        runnerSettings: RunnerSettings?,
        cmdLine: TargetedCommandLineBuilder,
        runnerId: String,
        state: GoRunningState<*>,
        commandLineType: GoRunningState.CommandLineType,
    ) {
        // the environment of this machine makes no sense in a container or on another host
        if (cmdLine.request !is LocalTargetEnvironmentRequest) return
        val parent = EnvironmentUtil.getEnvironmentMap()
        for ((name, value) in DirenvService.getInstance(configuration.project).awaitChanges().variables) {
            when {
                value == null -> continue
                // must match the SDK that the IDE runs
                name == "GOROOT" -> continue
                name.equals("PATH", ignoreCase = true) -> {
                    val current = cmdLine.getEnvironmentVariable(name) ?: TargetValue.fixed("")
                    cmdLine.addEnvironmentVariable(
                        name, TargetValue.map(current) { replaceInheritedPath(it, parent[name], value) },
                    )
                }
                else -> cmdLine.addEnvironmentVariable(name, value)
            }
        }
    }

    /** Only called for processes on this machine, with the complete environment. This removes what direnv unsets. */
    override fun patchCommandLine(
        configuration: GoRunConfigurationBase<*>,
        runnerSettings: RunnerSettings?,
        cmdLine: GeneralCommandLine,
        runnerId: String,
    ) = DirenvService.getInstance(configuration.project).awaitChanges().mergeInto(cmdLine)
}
