package io.github.sadan4.direnv.ui

import com.intellij.ide.BrowserUtil
import com.intellij.notification.Notification
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.notification.NotificationsManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import io.github.sadan4.direnv.DirenvBundle
import io.github.sadan4.direnv.DirenvNotFoundException
import io.github.sadan4.direnv.DirenvService
import io.github.sadan4.direnv.DirenvState

internal object DirenvNotifications {
    private const val GROUP = "direnv"
    private const val BLOCKED_GROUP = "direnv.blocked"
    private const val INSTALLATION_URL = "https://direnv.net/docs/installation.html"

    fun blocked(project: Project, blocked: DirenvState.Blocked) {
        val path = StringUtil.escapeXmlEntities(blocked.path.toString())
        val text = when {
            blocked.requiredFiles.isEmpty() -> DirenvBundle.message("notification.blocked", path)
            else -> {
                val files = StringUtil.escapeXmlEntities(blocked.requiredFiles.joinToString())
                DirenvBundle.message("notification.blocked.required", path, files)
            }
        }
        val service = DirenvService.getInstance(project)
        create(BLOCKED_GROUP, text, NotificationType.WARNING)
            .addAction(NotificationAction.createSimpleExpiring(DirenvBundle.message("notification.allow")) {
                service.allow(blocked.path, blocked.requiredFiles)
            })
            .addAction(NotificationAction.createSimpleExpiring(DirenvBundle.message("notification.view")) {
                service.open(blocked.path)
            })
            .notify(project)
    }

    fun failed(project: Project, error: Exception) {
        val notification = failure(error.message.orEmpty())
        if (error is DirenvNotFoundException) {
            notification
                .addAction(NotificationAction.createSimple(DirenvBundle.message("notification.install")) {
                    BrowserUtil.browse(INSTALLATION_URL)
                })
                .addAction(NotificationAction.createSimple(DirenvBundle.message("notification.configure")) {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, DirenvConfigurable::class.java)
                })
        }
        notification.notify(project)
    }

    fun failed(project: Project, message: String) = failure(message).notify(project)

    fun untrusted(project: Project) =
        create(GROUP, DirenvBundle.message("notification.untrusted"), NotificationType.WARNING).notify(project)

    /** Removes earlier notifications, whose buttons would act on files that may have changed since. */
    fun expire(project: Project) {
        NotificationsManager.getNotificationsManager()
            .getNotificationsOfType(Notification::class.java, project)
            .filter { it.groupId == GROUP || it.groupId == BLOCKED_GROUP }
            .forEach(Notification::expire)
    }

    private fun failure(message: String) = create(
        GROUP,
        DirenvBundle.message("notification.failed", StringUtil.escapeXmlEntities(message)),
        NotificationType.ERROR,
    )

    private fun create(group: String, text: String, type: NotificationType) =
        NotificationGroupManager.getInstance().getNotificationGroup(group).createNotification(text, type)
}
