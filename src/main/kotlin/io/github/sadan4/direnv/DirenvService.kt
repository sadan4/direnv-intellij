package io.github.sadan4.direnv

import com.intellij.execution.ExecutionException
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.runBlockingCancellable
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.ide.progress.withBackgroundProgress
import com.intellij.ui.EditorNotifications
import com.intellij.util.EnvironmentUtil
import io.github.sadan4.direnv.ui.DirenvNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val LOG = logger<DirenvService>()

/**
 * Loads the direnv environment of a project and keeps it up to date.
 *
 * All projects share one IDE process, so unlike the VS Code extension this never changes the environment
 * of the process itself. The changes are kept here and applied to each process the IDE starts for the project.
 */
@Service(Service.Level.PROJECT)
@State(name = "Direnv", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class DirenvService(
    private val project: Project,
    private val scope: CoroutineScope,
) : SimplePersistentStateComponent<DirenvService.Options>(Options()), Disposable {

    class Options : BaseState() {
        /** The directory of an .envrc the user picked instead of the one for the project root. */
        var directory by string()
    }

    private val mutableStatus = MutableStateFlow<DirenvState>(DirenvState.Empty)
    val status: StateFlow<DirenvState> = mutableStatus.asStateFlow()

    /** The changes to apply to new processes. */
    @Volatile
    var changes: EnvironmentChanges = EnvironmentChanges.EMPTY
        private set

    private val watcher = DirenvWatcher(this) { reload(WATCH_DELAY) }
    private val lock = Any()
    private var loading: Job? = null

    private val root: Path? get() = project.basePath?.let(Path::of)

    val directory: Path?
        get() = state.directory?.let { stored ->
            try {
                Path.of(stored).takeIf(Files::isDirectory)
            } catch (_: InvalidPathException) {
                null
            }
        } ?: root

    /** Starts the first load unless one was already requested. */
    fun ensureLoaded() {
        synchronized(lock) {
            if (loading == null) reload()
        }
    }

    /** Loads the environment again, replacing a load that is still running. */
    fun reload(after: Duration = Duration.ZERO): Job = synchronized(lock) {
        val previous = loading
        scope.launch {
            previous?.cancel()
            previous?.join()
            delay(after)
            load()
        }.also { loading = it }
    }

    /** Forgets the environment and a picked .envrc, then loads the one for the project root. */
    fun reset() {
        state.directory = null
        changes = EnvironmentChanges.EMPTY
        reload()
    }

    fun loadFrom(envrc: Path) {
        state.directory = envrc.parent.toString()
        reload()
    }

    /** Must only be called in response to the user asking to allow [envrc]. */
    fun allow(envrc: Path, requiredFiles: List<String> = emptyList()): Job = launchCommand {
        save(envrc)
        cli().allow(envrc, requiredFiles)
    }

    fun deny(envrc: Path): Job = launchCommand { cli().deny(envrc) }

    /** Opens the .envrc that applies to the project, creating one if there is none. */
    fun openEnvrc(): Job = launchReporting {
        val directory = directory ?: return@launchReporting
        val found = cli().status(directory).path?.let(Path::of)
        openInEditor(found ?: root?.resolve(ENVRC) ?: return@launchReporting)
    }

    /** Opens the .envrc in the project root, creating it if needed. */
    fun createEnvrc(): Job = launchReporting {
        openInEditor(root?.resolve(ENVRC) ?: return@launchReporting)
    }

    fun open(envrc: Path): Job = launchReporting { openInEditor(envrc) }

    /**
     * The changes to apply to a process that is about to start, waiting briefly for a load in progress.
     * Must not be called on the UI thread or under a read lock.
     */
    fun awaitChanges(): EnvironmentChanges {
        ensureLoaded()
        val job = synchronized(lock) { loading }
        val application = ApplicationManager.getApplication()
        if (job != null && job.isActive && !application.isDispatchThread && !application.isReadAccessAllowed) {
            runBlockingCancellable {
                withTimeoutOrNull(MAX_WAIT) { job.join() }
            }
        }
        return changes
    }

    override fun dispose() = Unit

    private suspend fun load() {
        val directory = directory ?: return
        DirenvNotifications.expire(project)
        if (!TrustedProjects.isProjectTrusted(project)) {
            LOG.info("Not loading direnv: the project is not trusted")
            changes = EnvironmentChanges.EMPTY
            publish(DirenvState.Empty)
            return
        }

        val before = mutableStatus.value
        publish(DirenvState.Loading)
        try {
            withBackgroundProgress(project, DirenvBundle.message("progress.loading")) {
                loadFrom(directory, cli())
            }
        } catch (e: CancellationException) {
            // Either a newer load replaces this one, or the user cancelled the progress.
            coroutineContext.ensureActive()
            publish(before)
        } catch (e: ExecutionException) {
            publish(DirenvState.Failed(e.message.orEmpty()))
            DirenvNotifications.failed(project, e)
        }
    }

    private suspend fun loadFrom(directory: Path, cli: DirenvCli) {
        val result = cli.export(directory)
        val watched = (result.watchedPaths + directory.resolve(ENVRC).toString()).map(Path::of)
        withContext(Dispatchers.IO) { watcher.watch(watched) }

        when (result) {
            is ExportResult.Loaded -> loaded(directory, result.changes, cli)
            is ExportResult.Blocked -> {
                changes = EnvironmentChanges.EMPTY
                val blocked = DirenvState.Blocked(Path.of(result.path), result.requiredFiles, denied = false)
                publish(blocked)
                // an editor showing the file has a banner with the same question
                val selected = withContext(Dispatchers.EDT) {
                    FileEditorManager.getInstance(project).selectedFiles.map(VirtualFile::getPath)
                }
                if (blocked.path.invariant() !in selected) DirenvNotifications.blocked(project, blocked)
            }
            is ExportResult.Failed -> {
                // keep the last environment that loaded
                publish(DirenvState.Failed(result.message))
                DirenvNotifications.failed(project, result.message)
            }
        }
    }

    private suspend fun loaded(directory: Path, loaded: EnvironmentChanges, cli: DirenvCli) {
        changes = loaded
        val base = EnvironmentUtil.getEnvironmentMap()
        if (loaded.visible.isEmpty() && DirenvOutput.FILE in loaded.variables) {
            // direnv stays silent about an .envrc the user denied, and exports only its own variables
            val status = cli.status(directory)
            if (status.denied && status.path != null) {
                changes = EnvironmentChanges.EMPTY
                publish(DirenvState.Blocked(Path.of(status.path), emptyList(), denied = true))
                return
            }
        }
        if (loaded.variables.isEmpty() && DirenvOutput.FILE !in base) {
            publish(DirenvState.Empty)
            return
        }
        // names only: the values may be secrets
        LOG.info("Loaded direnv from $directory: ${loaded.visible.keys.sorted()}")
        publish(DirenvState.Loaded(loaded.summarize(base), directory.takeIf { it != root }))
    }

    private fun publish(state: DirenvState) {
        mutableStatus.value = state
        EditorNotifications.getInstance(project).updateAllNotifications()
    }

    private fun cli(): DirenvCli {
        val settings = DirenvSettings.getInstance()
        return DirenvCli(settings.executable, settings.state.extraEnvironment.toMap())
    }

    /** Runs a command that changes what direnv allows, then loads the result. */
    private fun launchCommand(command: suspend () -> Unit): Job = launchReporting {
        command()
        reload()
    }

    private fun launchReporting(action: suspend () -> Unit): Job = scope.launch {
        if (!TrustedProjects.isProjectTrusted(project)) {
            DirenvNotifications.untrusted(project)
            return@launch
        }
        try {
            action()
        } catch (e: ExecutionException) {
            DirenvNotifications.failed(project, e)
        }
    }

    /** direnv allows what is on disk, which should be what the user sees in the editor. */
    private suspend fun save(path: Path) = withContext(Dispatchers.EDT) {
        val file = LocalFileSystem.getInstance().findFileByNioFile(path) ?: return@withContext
        val documents = FileDocumentManager.getInstance()
        documents.getCachedDocument(file)?.let(documents::saveDocument)
    }

    private suspend fun openInEditor(path: Path) {
        val file = withContext(Dispatchers.IO) {
            if (Files.notExists(path)) Files.createFile(path)
            VfsUtil.findFile(path, true)
        } ?: return
        withContext(Dispatchers.EDT) {
            FileEditorManager.getInstance(project).openFile(file, true)
        }
    }

    companion object {
        const val ENVRC = ".envrc"
        private val WATCH_DELAY = 300.milliseconds
        private val MAX_WAIT = 5.seconds

        fun getInstance(project: Project): DirenvService = project.service()
    }
}

/** The path the way the virtual file system spells it. */
internal fun Path.invariant(): String = toString().replace('\\', '/')
