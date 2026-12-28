package io.github.sadan4.direnv

import java.nio.file.Path

/** What the status bar shows for a project. */
sealed interface DirenvState {
    data object Loading : DirenvState

    /** No .envrc applies to the project. */
    data object Empty : DirenvState

    /** [directory] is set if the user loaded an .envrc from outside the project root. */
    data class Loaded(val summary: ChangeSummary, val directory: Path?) : DirenvState

    /** The .envrc needs the user's approval, or the user has [denied] it. */
    data class Blocked(val path: Path, val requiredFiles: List<String>, val denied: Boolean) : DirenvState

    data class Failed(val message: String) : DirenvState
}
