package zip.sadan.direnv.integration

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.tools.ToolsCustomizer
import zip.sadan.direnv.DirenvService

/** Applies the environment to the user's External Tools. */
internal class DirenvToolsCustomizer : ToolsCustomizer() {
    override fun customizeCommandLine(dataContext: DataContext, commandLine: GeneralCommandLine): GeneralCommandLine {
        val project = CommonDataKeys.PROJECT.getData(dataContext) ?: return commandLine
        DirenvService.getInstance(project).awaitChanges().mergeInto(commandLine)
        return commandLine
    }
}
