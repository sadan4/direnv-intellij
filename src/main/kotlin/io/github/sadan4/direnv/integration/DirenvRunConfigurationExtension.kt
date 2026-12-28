package io.github.sadan4.direnv.integration

import com.intellij.execution.RunConfigurationExtension
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunnerSettings
import com.intellij.execution.target.TargetEnvironmentAwareRunProfile
import com.intellij.util.EnvironmentUtil
import io.github.sadan4.direnv.DirenvService

/** Applies the environment to run configurations that start a JVM, such as applications and tests. */
internal class DirenvRunConfigurationExtension : RunConfigurationExtension() {
    override fun isApplicableFor(configuration: RunConfigurationBase<*>): Boolean =
        // the environment of this machine makes no sense in a container or on another host
        (configuration as? TargetEnvironmentAwareRunProfile)?.defaultTargetName == null

    override fun <T : RunConfigurationBase<*>> updateJavaParameters(
        configuration: T,
        params: JavaParameters,
        runnerSettings: RunnerSettings?,
    ) {
        val merged = DirenvService.getInstance(configuration.project).awaitChanges()
            .merge(ProcessEnvironment(params.env, params.isPassParentEnvs), EnvironmentUtil.getEnvironmentMap())
        params.env = merged.variables
        params.isPassParentEnvs = merged.passParent
    }
}
