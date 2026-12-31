package io.github.xmarzl.openguitartuner

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Version numbers like "v1.0.12"; only the numeric parts count. */
object Version {
    fun parse(text: String): List<Int> =
        Regex("\\d+").findAll(text.substringBefore('-')).map { it.value.toIntOrNull() ?: 0 }.toList()

    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate)
        val b = parse(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/**
 * Self-update from GitHub Releases: looks up the latest release, and if it is newer than the
 * running app, downloads its APK and hands it to the system installer.
 *
 * [onStatus] is called on the main thread with a short status text, or null when idle.
 * [launch] starts an activity from the visible screen (the installer's confirmation dialog).
 */
class Updater(
    private val context: Context,
    private val launch: (Intent) -> Unit,
    private val onStatus: (String?) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    /** Set when installing failed: where the user can fetch the APK by hand instead. */
    var manualDownloadUrl: String? = null
        private set

    private val installTimeout = Runnable {
        failed(context.getString(R.string.update_no_answer))
    }

    init {
        current = this
    }

    fun release() {
        if (current === this) current = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    /** [manual] checks report every outcome; automatic ones stay quiet unless there is an update. */
    fun checkAndInstall(manual: Boolean = false) {
        if (running) return
        running = true
        manualDownloadUrl = null
        if (manual) status(context.getString(R.string.update_checking))
        thread(name = "updater") {
            try {
                val updating = run()
                if (!updating && manual) {
                    status(context.getString(R.string.update_current))
                    status(null, delayMs = 4_000)
                }
            } catch (e: Exception) {
                // Offline, rate-limited, no release yet …
                Log.w(TAG, "Update check failed", e)
                status(if (manual) context.getString(R.string.update_failed) else null)
                if (manual) status(null, delayMs = 4_000)
            } finally {
                running = false
            }
        }
    }

    /** Returns true if a newer release was found and handed to the installer. */
    private fun run(): Boolean {
        val api = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"
        val release = JSONObject(open(api).inputStream.bufferedReader().use { it.readText() })
        val tag = release.getString("tag_name")
        if (!Version.isNewer(tag, BuildConfig.VERSION_NAME)) return false

        val assets = release.getJSONArray("assets")
        val apkUrl = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk") }
            ?.getString("browser_download_url") ?: return false
        pendingUrl = apkUrl

        if (!context.packageManager.canRequestPackageInstalls()) {
            // The user first has to allow this app to install updates at all.
            status(context.getString(R.string.update_allow))
            mainHandler.post {
                launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                )
            }
            return true
        }

        status(context.getString(R.string.update_downloading, tag))
        val apk = File(context.cacheDir, "update.apk")
        open(apkUrl).inputStream.use { input -> apk.outputStream().use { input.copyTo(it) } }

        status(context.getString(R.string.update_installing, tag))
        try {
            install(apk)
            mainHandler.postDelayed(installTimeout, 25_000)
        } catch (e: Exception) {
            Log.w(TAG, "Install failed", e)
            failed(e.message ?: e.javaClass.simpleName)
        } finally {
            apk.delete()
        }
        return true
    }

    private var pendingUrl: String? = null

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        if (connection.responseCode != 200) error("HTTP ${connection.responseCode} for $url")
        return connection
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Once the app has updated itself with the user's consent, later updates are silent.
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("update.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val callback = PendingIntent.getBroadcast(
                context, sessionId, Intent(context, UpdateReceiver::class.java), flags
            )
            session.commit(callback.intentSender)
        }
    }

    /** The installer's answer, delivered through [UpdateReceiver] on the main thread. */
    private fun onInstallerResult(intent: Intent) {
        mainHandler.removeCallbacks(installTimeout)
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    failed("no confirmation")
                } else {
                    try {
                        launch(confirm)
                    } catch (e: Exception) {
                        failed(e.message ?: e.javaClass.simpleName)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> status(null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> status(null) // declined by the user
            else -> failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "?")
        }
    }

    private fun failed(reason: String) {
        Log.w(TAG, "Install failed: $reason")
        manualDownloadUrl = pendingUrl
        status(context.getString(R.string.update_install_failed, reason.take(60)))
    }

    private fun status(text: String?, delayMs: Long = 0) {
        mainHandler.postDelayed({ onStatus(text) }, delayMs)
    }

    companion object {
        private const val TAG = "Updater"
        private var current: Updater? = null

        fun dispatchInstallerResult(context: Context, intent: Intent) {
            val updater = current
            if (updater != null) {
                updater.onInstallerResult(intent)
                return
            }
            // App screen is gone: still try to show the confirmation dialog.
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Receives the installer's result and passes it on to the [Updater]. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Updater.dispatchInstallerResult(context, intent)
    }
}
