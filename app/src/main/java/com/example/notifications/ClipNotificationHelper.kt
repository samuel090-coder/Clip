package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

private const val TAG = "ClipNotificationHelper"

object ClipNotificationHelper {
    const val CHANNEL_ID = "clipforge_processing"
    const val EXTRA_OPEN_PROJECT_ID = "extra_open_project_id"
    private const val NOTIF_ID_CLIPS_READY = 1001
    private const val NOTIF_ID_EXPORT_DONE = 1002
    private const val NOTIF_ID_ERROR = 1003

    @Volatile
    var isAppInForeground: Boolean = false

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Clip Processing",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts when AI highlight clipping or MP4 exports finish"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showClipsReady(
        context: Context,
        projectId: Long,
        projectTitle: String,
        clipCount: Int
    ) {
        if (isAppInForeground) return
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PROJECT_ID, projectId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            projectId.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val label = if (clipCount == 1) "1 clip is ready" else "$clipCount clips are ready"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("ClipForge finished: $label")
            .setContentText("Tap to open highlights for \"$projectTitle\"")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        postSafely(context, NOTIF_ID_CLIPS_READY, notification)
    }

    fun showExportDone(
        context: Context,
        clipTitle: String,
        displayPath: String,
        outputUri: String,
        isVideo: Boolean
    ) {
        if (isAppInForeground) return
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val openIntent = if (isVideo) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(outputUri), "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_EXPORT_DONE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isVideo) "MP4 clip saved" else "Highlight plan saved"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$title: $clipTitle")
            .setContentText("Saved to $displayPath")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        postSafely(context, NOTIF_ID_EXPORT_DONE, notification)
    }

    fun showError(context: Context, title: String, message: String) {
        if (isAppInForeground) return
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_ERROR,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        postSafely(context, NOTIF_ID_ERROR, notification)
    }

    private fun postSafely(
        context: Context,
        id: Int,
        notification: android.app.Notification
    ) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission missing when posting notification", e)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post notification", e)
        }
    }
}
