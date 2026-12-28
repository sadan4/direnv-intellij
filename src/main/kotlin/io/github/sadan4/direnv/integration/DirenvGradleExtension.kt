package io.github.sadan4.direnv.integration

import com.intellij.openapi.externalSystem.service.execution.ExternalSystemExecutionAware.Companion.getEnvironmentConfigurationProvider
import com.intellij.util.EnvironmentUtil
import io.github.sadan4.direnv.DirenvService
import org.jetbrains.plugins.gradle.service.execution.GradleExecutionContext
import org.jetbrains.plugins.gradle.service.project.GradleExecutionHelperExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings

/** Applies the environment when Gradle syncs the project or runs tasks. */
internal class DirenvGradleExtension : GradleExecutionHelperExtension {
    override fun configureSettings(settings: GradleExecutionSettings, context: GradleExecutionContext) {
        // the environment of this machine makes no sense in a container or on another host
        if (settings.getEnvironmentConfigurationProvider() != null) return
        val merged = DirenvService.getInstance(context.project).awaitChanges()
            .merge(ProcessEnvironment(settings.env, settings.isPassParentEnvs), EnvironmentUtil.getEnvironmentMap())
        settings.withEnvironmentVariables(merged.variables).passParentEnvs(merged.passParent)
    }
}
