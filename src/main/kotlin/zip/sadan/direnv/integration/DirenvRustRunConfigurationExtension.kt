package zip.sadan.direnv.integration

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RunnerSettings
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import org.rust.cargo.runconfig.CargoCommandConfigurationExtension
import org.rust.cargo.runconfig.ConfigurationExtensionContext
import org.rust.cargo.runconfig.command.CargoCommandConfiguration
import zip.sadan.direnv.DirenvService

/**
 * Applies the environment to Rust programs that the IDE starts without Cargo, such as for profiling.
 *
 * The IDE doesn't call this for debugging, see [DirenvRustDebugConfigurator],
 * or for running Cargo itself, see [DirenvCargoCustomizer].
 */
internal class DirenvRustRunConfigurationExtension : CargoCommandConfigurationExtension() {
    override fun isApplicableFor(configuration: CargoCommandConfiguration): Boolean = true

    override fun isEnabledFor(
        applicableConfiguration: CargoCommandConfiguration,
        runnerSettings: RunnerSettings?,
    ): Boolean = true

    override fun patchCommandLine(
        configuration: CargoCommandConfiguration,
        environment: ExecutionEnvironment,
        cmdLine: GeneralCommandLine,
        context: ConfigurationExtensionContext,
    ) = applyDirenv(configuration, cmdLine)

    override fun attachToProcess(
        configuration: CargoCommandConfiguration,
        handler: ProcessHandler,
        environment: ExecutionEnvironment,
        context: ConfigurationExtensionContext,
    ) = Unit
}

internal fun applyDirenv(configuration: CargoCommandConfiguration, program: GeneralCommandLine) {
    // the environment of this machine makes no sense in a container or on another host
    if (configuration.defaultTargetName != null) return
    val changes = DirenvService.getInstance(configuration.project).awaitChanges()
    program.withEnvironment(changes.applyToPath(program.environment, program.parentEnvironment))
    changes.mergeInto(program)
}
