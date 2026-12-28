package io.github.sadan4.direnv

import com.intellij.ide.trustedProjects.TrustedProjectsListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

internal class DirenvProjectActivity : ProjectActivity {
    override suspend fun execute(project: Project) = DirenvService.getInstance(project).ensureLoaded()
}

internal class DirenvTrustListener : TrustedProjectsListener {
    override fun onProjectTrusted(project: Project) {
        DirenvService.getInstance(project).reload()
    }
}
