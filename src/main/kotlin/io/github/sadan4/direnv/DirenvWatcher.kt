package io.github.sadan4.direnv

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import java.nio.file.Path

/** Reports changes to the files direnv watches, including files that don't exist yet and files outside the project. */
internal class DirenvWatcher(parent: Disposable, private val onChange: () -> Unit) : Disposable {
    @Volatile
    private var watched: Set<String> = emptySet()
    private var requests: Set<LocalFileSystem.WatchRequest> = emptySet()

    init {
        Disposer.register(parent, this)
        ApplicationManager.getApplication().messageBus.connect(this)
            .subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
                override fun after(events: List<VFileEvent>) {
                    if (!DirenvSettings.getInstance().state.watchForChanges) return
                    if (events.any { it.path in watched }) onChange()
                }
            })
    }

    @Synchronized
    fun watch(paths: Collection<Path>) {
        val fileSystem = LocalFileSystem.getInstance()
        val updated = paths.mapTo(HashSet()) { it.invariant() }
        if (updated == watched) return
        requests = fileSystem.replaceWatchedRoots(requests, emptySet(), updated)
        for (path in paths) {
            // Events only arrive for files the virtual file system knows, and new files only in directories it has listed.
            path.parent?.let(fileSystem::refreshAndFindFileByNioFile)?.children
            fileSystem.refreshAndFindFileByNioFile(path)
        }
        watched = updated
    }

    @Synchronized
    override fun dispose() {
        LocalFileSystem.getInstance().removeWatchedRoots(requests)
        requests = emptySet()
        watched = emptySet()
    }
}
