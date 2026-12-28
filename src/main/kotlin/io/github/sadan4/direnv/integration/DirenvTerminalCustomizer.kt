package io.github.sadan4.direnv.integration

import com.intellij.openapi.project.Project
import com.intellij.platform.eel.EelDescriptor
import com.intellij.platform.eel.provider.LocalEelDescriptor
import io.github.sadan4.direnv.DirenvService
import org.jetbrains.plugins.terminal.LocalTerminalCustomizer

internal class DirenvTerminalCustomizer : LocalTerminalCustomizer() {
    override fun customizeCommandAndEnvironment(
        project: Project,
        workingDirectory: String?,
        shellCommand: List<String>,
        envs: MutableMap<String, String>,
        eelDescriptor: EelDescriptor,
    ): List<String> {
        // the environment of this machine makes no sense in a container or in WSL
        if (eelDescriptor == LocalEelDescriptor) {
            for ((name, value) in DirenvService.getInstance(project).awaitChanges().variables) {
                // The terminal adds these to the environment of the IDE, so leaving a variable out doesn't unset it.
                envs[name] = value.orEmpty()
            }
        }
        return shellCommand
    }
}
