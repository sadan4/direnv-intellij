package zip.sadan.direnv.integration

import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.target.local.LocalTargetEnvironmentRequest
import com.intellij.javascript.nodejs.execution.AbstractNodeTargetRunProfile
import com.intellij.javascript.nodejs.execution.NodeTargetRun
import com.intellij.javascript.nodejs.execution.runConfiguration.AbstractNodeRunConfigurationExtension
import com.intellij.javascript.nodejs.execution.runConfiguration.NodeRunConfigurationLaunchSession
import com.intellij.util.EnvironmentUtil
import zip.sadan.direnv.DirenvService

/**
 * Applies the environment to Node.js and npm run configurations.
 *
 * The IDE doesn't call this extension point for its test runners, such as Jest, Vitest and Mocha.
 */
internal class DirenvNodeRunConfigurationExtension : AbstractNodeRunConfigurationExtension() {
    override fun isApplicableFor(configuration: AbstractNodeTargetRunProfile): Boolean = true

    override fun createLaunchSession(
        configuration: AbstractNodeTargetRunProfile,
        environment: ExecutionEnvironment,
    ): NodeRunConfigurationLaunchSession = DirenvLaunchSession()
}

private class DirenvLaunchSession : NodeRunConfigurationLaunchSession() {
    /** Runs after the IDE has applied the run configuration, and before it adds the directory of Node.js to the PATH. */
    override fun addNodeOptionsTo(targetRun: NodeTargetRun) {
        // the environment of this machine makes no sense in a container or on another host
        if (targetRun.request !is LocalTargetEnvironmentRequest) return
        val data = targetRun.envData
        val merged = DirenvService.getInstance(targetRun.project).awaitChanges()
            .merge(ProcessEnvironment(data.envs, data.isPassParentEnvs), EnvironmentUtil.getEnvironmentMap())
        targetRun.envData = data.with(merged.variables).with(merged.passParent)
    }
}
