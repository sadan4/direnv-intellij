package io.github.sadan4.direnv.ui

import com.intellij.execution.configuration.EnvironmentVariablesTextFieldWithBrowseButton
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.wm.WindowManager
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.toMutableProperty
import io.github.sadan4.direnv.DirenvBundle
import io.github.sadan4.direnv.DirenvService
import io.github.sadan4.direnv.DirenvSettings

internal class DirenvConfigurable : BoundConfigurable(DirenvBundle.message("settings.name")) {
    private val settings = DirenvSettings.getInstance()

    override fun createPanel(): DialogPanel = panel {
        val options = settings.state
        row(DirenvBundle.message("settings.executable")) {
            textFieldWithBrowseButton(
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
                    .withTitle(DirenvBundle.message("settings.executable.browse")),
            )
                .align(AlignX.FILL)
                .bindText({ settings.executable }, { options.executable = it.trim() })
        }
        row(DirenvBundle.message("settings.extraEnvironment")) {
            cell(EnvironmentVariablesTextFieldWithBrowseButton().apply { isPassParentEnvs = true })
                .align(AlignX.FILL)
                .comment(DirenvBundle.message("settings.extraEnvironment.comment"))
                .bind(
                    { it.envs },
                    { field, value -> field.envs = value },
                    ::extraEnvironment.toMutableProperty(),
                )
        }
        row {
            checkBox(DirenvBundle.message("settings.watchForChanges")).bindSelected(options::watchForChanges)
        }
        row {
            checkBox(DirenvBundle.message("settings.showChangesCount")).bindSelected(options::showChangesCount)
        }
    }

    private var extraEnvironment: Map<String, String>
        get() = settings.state.extraEnvironment.toMap()
        set(value) {
            settings.state.extraEnvironment = value.toMutableMap()
        }

    override fun apply() {
        val before = settings.executable to extraEnvironment
        super.apply()
        val reload = before != settings.executable to extraEnvironment
        for (project in ProjectManager.getInstance().openProjects) {
            if (reload) DirenvService.getInstance(project).reload()
            WindowManager.getInstance().getStatusBar(project)?.updateWidget(DirenvStatusBarWidget.ID)
        }
    }
}
