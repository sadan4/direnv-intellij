package zip.sadan.direnv.integration

import com.jetbrains.cidr.execution.debugger.CidrDebugProcess
import com.jetbrains.cidr.execution.debugger.CidrDebugProcessConfigurator
import org.rust.cargo.runconfig.command.CargoCommandConfiguration

/** Applies the environment to Rust programs that the debugger starts. */
internal class DirenvRustDebugConfigurator : CidrDebugProcessConfigurator {
    override fun configure(process: CidrDebugProcess) = Unit

    override fun configureBeforeTargetLoaded(process: CidrDebugProcess) {
        val configuration = process.session.runProfile as? CargoCommandConfiguration ?: return
        applyDirenv(configuration, process.runParameters.installer.install())
    }
}
