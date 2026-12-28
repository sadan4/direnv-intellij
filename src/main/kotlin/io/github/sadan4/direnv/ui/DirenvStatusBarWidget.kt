package io.github.sadan4.direnv.ui

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.NlsContexts
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.util.Consumer
import io.github.sadan4.direnv.DirenvBundle
import io.github.sadan4.direnv.DirenvService
import io.github.sadan4.direnv.DirenvSettings
import io.github.sadan4.direnv.DirenvState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.awt.Component
import java.awt.event.MouseEvent
import java.nio.file.Path

internal class DirenvStatusBarWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = DirenvStatusBarWidget.ID

    override fun getDisplayName(): String = DirenvBundle.message("status.name")

    override fun createWidget(project: Project, scope: CoroutineScope): StatusBarWidget =
        DirenvStatusBarWidget(project, scope)
}

internal class DirenvStatusBarWidget(
    private val project: Project,
    private val scope: CoroutineScope,
) : StatusBarWidget, StatusBarWidget.TextPresentation {
    private val service = DirenvService.getInstance(project)
    private var updates: Job? = null

    override fun ID(): String = ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) {
        updates = scope.launch {
            service.status.collect { statusBar.updateWidget(ID) }
        }
    }

    override fun dispose() {
        updates?.cancel()
    }

    override fun getAlignment(): Float = Component.CENTER_ALIGNMENT

    override fun getText(): @NlsContexts.Label String =
        text(service.status.value, DirenvSettings.getInstance().state.showChangesCount, project.basePath?.let(Path::of))

    override fun getTooltipText(): @NlsContexts.Tooltip String = tooltip(service.status.value)

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer {
        when (val state = service.status.value) {
            DirenvState.Loading -> Unit
            DirenvState.Empty -> service.createEnvrc()
            is DirenvState.Blocked -> service.open(state.path)
            is DirenvState.Loaded, is DirenvState.Failed -> service.reload()
        }
    }

    companion object {
        const val ID = "io.github.sadan4.direnv"

        fun text(state: DirenvState, showCounts: Boolean, root: Path?): String = when (state) {
            DirenvState.Loading -> DirenvBundle.message("status.loading")
            DirenvState.Empty -> DirenvBundle.message("status.empty")
            is DirenvState.Loaded -> listOfNotNull(
                DirenvBundle.message("status.loaded"),
                state.directory?.let { if (root != null && it.root == root.root) root.relativize(it) else it }?.toString(),
                state.summary.takeIf { showCounts }?.let {
                    DirenvBundle.message("status.loaded.counts", it.added, it.changed, it.removed)
                },
            ).joinToString(" ")
            is DirenvState.Blocked -> DirenvBundle.message("status.blocked")
            is DirenvState.Failed -> DirenvBundle.message("status.failed")
        }

        fun tooltip(state: DirenvState): String = when (state) {
            DirenvState.Loading -> DirenvBundle.message("status.loading.tooltip")
            DirenvState.Empty -> DirenvBundle.message("status.empty.tooltip")
            is DirenvState.Loaded -> with(state.summary) {
                when (val directory = state.directory) {
                    null -> DirenvBundle.message("status.loaded.tooltip", added, changed, removed)
                    else -> DirenvBundle.message("status.loaded.tooltip.directory", added, changed, removed, directory)
                }
            }
            is DirenvState.Blocked -> DirenvBundle.message("status.blocked.tooltip", state.path)
            is DirenvState.Failed -> DirenvBundle.message("status.failed.tooltip", state.message)
        }
    }
}
