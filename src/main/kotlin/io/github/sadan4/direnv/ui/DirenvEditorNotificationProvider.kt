package io.github.sadan4.direnv.ui

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import io.github.sadan4.direnv.DirenvBundle
import io.github.sadan4.direnv.DirenvService
import io.github.sadan4.direnv.DirenvState
import io.github.sadan4.direnv.invariant
import java.util.function.Function
import javax.swing.JComponent

/** Offers to allow a blocked .envrc while the user is looking at it. */
internal class DirenvEditorNotificationProvider : EditorNotificationProvider, DumbAware {
    override fun collectNotificationData(
        project: Project,
        file: VirtualFile,
    ): Function<in FileEditor, out JComponent?>? {
        val service = DirenvService.getInstance(project)
        val blocked = service.status.value as? DirenvState.Blocked ?: return null
        if (file.path != blocked.path.invariant()) return null
        val text = when {
            blocked.denied -> DirenvBundle.message("banner.denied")
            blocked.requiredFiles.isEmpty() -> DirenvBundle.message("banner.blocked")
            else -> DirenvBundle.message("banner.blocked.required", blocked.requiredFiles.joinToString())
        }
        return Function { editor ->
            EditorNotificationPanel(editor, EditorNotificationPanel.Status.Warning).apply {
                this.text = text
                createActionLabel(DirenvBundle.message("notification.allow")) {
                    service.allow(blocked.path, blocked.requiredFiles)
                }
            }
        }
    }
}
