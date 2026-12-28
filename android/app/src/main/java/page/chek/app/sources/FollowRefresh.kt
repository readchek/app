package page.chek.app.sources

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.chek.app.AppContainer
import page.chek.app.ChekApplication
import page.chek.app.R
import java.util.concurrent.TimeUnit

/** The extra a notification's intent carries to say which screen to open. */
const val EXTRA_OPEN = "page.chek.app.open"

/** [EXTRA_OPEN]'s value for the Updates screen. */
const val OPEN_UPDATES = "updates"

/**
 * Checks the series you follow for new chapters while the app is closed,
 * and tells you about them, so following means hearing about new chapters
 * rather than remembering to look. Android runs it when it sees fit, every
 * few hours at most, and only with a network.
 */
object FollowRefresh {
    private const val WORK_NAME = "follows.check"

    /**
     * Asks for the check every four hours, since every check is a request
     * to each site per series. Keeps an earlier request rather than
     * restarting its clock.
     */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<FollowCheckWorker>(4, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** With nothing followed there's nothing to check. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class FollowCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = (applicationContext as ChekApplication).container
        val found = runCatching { app.follows.checkForNewChapters(force = true) }.getOrElse { return Result.retry() }
        app.follows.saved()
        FollowNotifications.notify(applicationContext, found)
        return Result.success()
    }
}

/** The notification about new chapters, and the permission to show it. */
object FollowNotifications {
    private const val CHANNEL = "new-chapters"
    private const val ID = 1001

    /** Android 13 and later ask before an app may notify; earlier ones don't. */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /**
     * One notification for everything a check found, replacing the last so
     * they don't pile up. Tapping it opens Updates.
     */
    fun notify(context: Context, found: List<FoundChapters>) {
        if (found.isEmpty() || needsPermission(context)) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "New Chapters", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Chek checks for new chapters in series you follow a few times a day and notifies you."
            }
        )
        val total = found.sumOf { it.count }
        val title = if (total == 1) "A new chapter is available." else "$total new chapters are available."
        val names = found.joinToString(", ") { it.follow.title }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            putExtra(EXTRA_OPEN, OPEN_UPDATES)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return
        val tap = PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(names)
            .setStyle(NotificationCompat.BigTextStyle().bigText(names))
            .setNumber(total)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission")
        manager.notify(ID, notification)
    }
}

/**
 * The screen a tapped notification asked for, until Home takes it. Set by
 * [handleOpenIntent], which MainActivity calls with each intent it gets.
 */
class OpenRequests {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun request(screen: String) { _pending.value = screen }

    /** Takes the request, so it's acted on once. */
    fun take(): String? = _pending.value.also { _pending.value = null }
}

val AppContainer.openRequests: OpenRequests get() = single { OpenRequests() }

/** Notes the screen [intent] asks to open, if any. Returns whether it asked for one. */
fun AppContainer.handleOpenIntent(intent: Intent?): Boolean {
    val screen = intent?.getStringExtra(EXTRA_OPEN) ?: return false
    openRequests.request(screen)
    intent.removeExtra(EXTRA_OPEN)
    return true
}
