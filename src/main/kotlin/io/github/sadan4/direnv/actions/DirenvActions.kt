package io.github.sadan4.direnv.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import io.github.sadan4.direnv.DirenvBundle
import io.github.sadan4.direnv.DirenvService
import io.github.sadan4.direnv.DirenvState
import java.nio.file.Path

private fun AnActionEvent.envrc(): VirtualFile? =
    getData(CommonDataKeys.VIRTUAL_FILE)?.takeIf { it.isInLocalFileSystem && it.name == DirenvService.ENVRC }

internal abstract class DirenvAction : DumbAwareAction() {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        perform(DirenvService.getInstance(e.project ?: return), e)
    }

    protected abstract fun perform(service: DirenvService, e: AnActionEvent)
}

internal class OpenEnvrcAction : DirenvAction() {
    override fun perform(service: DirenvService, e: AnActionEvent) {
        service.openEnvrc()
    }
}

internal class CreateEnvrcAction : DirenvAction() {
    override fun perform(service: DirenvService, e: AnActionEvent) {
        service.createEnvrc()
    }
}

internal class ReloadAction : DirenvAction() {
    override fun perform(service: DirenvService, e: AnActionEvent) {
        service.reload()
    }
}

internal class ResetAction : DirenvAction() {
    override fun perform(service: DirenvService, e: AnActionEvent) = service.reset()
}

/** An action on the .envrc file in the current editor. */
internal abstract class CurrentEnvrcAction : DirenvAction() {
    override fun update(e: AnActionEvent) {
        super.update(e)
        e.presentation.isEnabled = e.project != null && e.envrc() != null
    }

    override fun perform(service: DirenvService, e: AnActionEvent) {
        perform(service, e.envrc()?.toNioPath() ?: return)
    }

    protected abstract fun perform(service: DirenvService, envrc: Path)
}

internal class AllowAction : CurrentEnvrcAction() {
    override fun perform(service: DirenvService, envrc: Path) {
        val blocked = service.status.value as? DirenvState.Blocked
        service.allow(envrc, blocked?.takeIf { it.path == envrc }?.requiredFiles.orEmpty())
    }
}

internal class BlockAction : CurrentEnvrcAction() {
    override fun perform(service: DirenvService, envrc: Path) {
        service.deny(envrc)
    }
}

/** Loads the selected .envrc from the project view, or lets the user pick one. */
internal class LoadEnvrcAction : DirenvAction() {
    override fun update(e: AnActionEvent) {
        super.update(e)
        if (e.place == ActionPlaces.PROJECT_VIEW_POPUP) {
            e.presentation.isEnabledAndVisible = e.project != null && e.envrc() != null
        }
    }

    override fun perform(service: DirenvService, e: AnActionEvent) {
        val selected = e.envrc().takeIf { e.place == ActionPlaces.PROJECT_VIEW_POPUP } ?: choose(service, e) ?: return
        service.loadFrom(selected.toNioPath())
    }

    private fun choose(service: DirenvService, e: AnActionEvent): VirtualFile? {
        val descriptor = object : com.intellij.openapi.fileChooser.FileChooserDescriptor(
            FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor(),
        ) {
            override fun validateSelectedFiles(files: Array<VirtualFile>) {
                if (files.any { it.name != DirenvService.ENVRC }) throw Exception(DirenvBundle.message("load.not.envrc"))
            }
        }
        descriptor.title = DirenvBundle.message("load.dialog.title")
        descriptor.withShowHiddenFiles(true)
        val start = service.directory?.let { LocalFileSystem.getInstance().findFileByNioFile(it) }
        return FileChooser.chooseFile(descriptor, e.project, start)
    }
}
