package io.github.sadan4.direnv

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

/**
 * Stored per machine rather than in the project,
 * so that a repository can't choose which executable the plugin runs.
 */
@Service
@State(name = "DirenvSettings", storages = [Storage("direnv.xml")])
class DirenvSettings : SimplePersistentStateComponent<DirenvSettings.Options>(Options()) {
    class Options : BaseState() {
        var executable by string(DEFAULT_EXECUTABLE)
        var extraEnvironment by map<String, String>()
        var watchForChanges by property(true)
        var showChangesCount by property(true)
    }

    val executable: String get() = state.executable?.takeIf(String::isNotBlank) ?: DEFAULT_EXECUTABLE

    companion object {
        const val DEFAULT_EXECUTABLE = "direnv"

        fun getInstance(): DirenvSettings = service()
    }
}
