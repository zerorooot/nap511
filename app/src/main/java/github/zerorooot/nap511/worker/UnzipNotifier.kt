package github.zerorooot.nap511.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.ForegroundInfo
import github.zerorooot.nap511.MainActivity
import github.zerorooot.nap511.R

/**
 * 解压通知渲染层（巨石收敛：自 [UnzipAllFileWorker] 抽出）。
 *
 * Worker 保留任务编排（setForeground / doWork / 取消动作），本类收拢通知通道、
 * 进度条构建、前台信息与完成通知的渲染——通知 UI 与解压业务逻辑解耦。
 */
class UnzipNotifier(private val context: Context) {

    private val notificationManager =
        context.getSystemService(NotificationManager::class.java)

    fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "文件解压", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "文件在线解压结果"
            setShowBadge(false) // 进度条不需要应用图标上的小红点
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    fun createNotification(
        titleString: String, detailedText: String, shortCritical: String, progress: Int, max: Int
    ): NotificationCompat.Builder {
        val notificationBuilder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(titleString)
                .setContentText(detailedText)
                .setAutoCancel(false)
                .setSmallIcon(R.drawable.ic_splash_cloud_logo)
                .setOnlyAlertOnce(true)
                .setShortCriticalText(shortCritical)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setStyle(
                    NotificationCompat.ProgressStyle()
                        .setProgress(((progress.toFloat() / max) * 100).toInt())
                        .setProgressIndeterminate(progress == 0)
                )
                .setPriority(NotificationCompat.PRIORITY_MAX)

        if (Build.VERSION.SDK_INT >= 35) {
            notificationBuilder.setOngoing(true)
            notificationBuilder.setRequestPromotedOngoing(true)
        }

        notificationBuilder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        return notificationBuilder
    }

    fun getJumpPendingIntent(targetCid: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            action = "jump"
            putExtra("cid", targetCid)
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun createForegroundInfo(
        detailedText: String,
        progress: Int,
        max: Int
    ): ForegroundInfo {
        val build =
            createNotification("解压中", detailedText, "初始化", progress, max)
                .setContentIntent(getJumpPendingIntent("0"))
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return ForegroundInfo(
                NOTIFICATION_ID, build, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        }
        return ForegroundInfo(NOTIFICATION_ID, build)
    }

    fun notifyForeground(notification: Notification) {
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    fun showCompletionNotification(
        success: Boolean, message: String, info: String, cid: String
    ) {
        val channel = NotificationChannel(
            "unzip_completion_channel", "文件在线解压结果", NotificationManager.IMPORTANCE_HIGH
        )
        notificationManager.createNotificationChannel(channel)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            action = Intent.ACTION_VIEW
        }

        if (!success) {
            intent.data = "nap511://detail/unzipError?param=$info".toUri()
            intent.putExtra("message", info)
        } else {
            intent.data = "nap511://detail/jump?param=$cid".toUri()
            intent.putExtra("cid", cid)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationBuilder =
            NotificationCompat.Builder(context, "unzip_completion_channel")
                .setContentTitle(if (success) "解压完成" else "解压失败")
                .setContentText(message)
                .setSmallIcon(R.drawable.ic_splash_cloud_logo)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_MAX)

        if (Build.VERSION.SDK_INT >= 35) {
            notificationBuilder.setOngoing(true)
            notificationBuilder.setRequestPromotedOngoing(true)
        }

        notificationManager.notify(
            System.currentTimeMillis().toInt(), notificationBuilder.build()
        )
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "unzip_completion_channel"
    }
}