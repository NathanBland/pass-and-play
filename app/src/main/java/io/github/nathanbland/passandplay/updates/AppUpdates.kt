package io.github.nathanbland.passandplay.updates

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Updates the app from its releases on GitHub. The download must match GitHub's checksum, and Android
 * itself only lets an APK signed with the same key replace the app.
 *
 * From Android 12 an app may replace itself without asking, once its user has let it install apps,
 * which Android asks for at the first update. That closes the app, so it waits until nobody is
 * playing. Older versions always show Android's own question, so there it only happens on a tap.
 */
class AppUpdates private constructor(private val app: Context) : Updates {
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(app.cacheDir, "updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { OkHttpClient.Builder().callTimeout(DOWNLOAD_MINUTES, TimeUnit.MINUTES).build() }
    private val working = Mutex()
    private val installed: PackageInfo = app.packageManager.getPackageInfo(app.packageName, 0)

    /** A build made for development would otherwise replace itself with the published version. */
    private val isPublished = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0

    private var release by mutableStateOf(
        prefs.getString(KEY_RELEASE, null)?.let(Release::fromJson)?.takeIf { it.version.isNewerThan(version) },
    )
    private var checkedAt: Long? = null
    private var onScreen = false

    /** Set while something is going on that closing the app would interrupt, even in the background. */
    var isBusy: () -> Boolean = { false }

    override val version: String get() = installed.versionName.orEmpty()
    override val newest: String? get() = release?.version
    override var stage by mutableStateOf(release?.let(::found) ?: UpdateStage.UNKNOWN)
        private set

    private var automaticState by mutableStateOf(prefs.getBoolean(KEY_AUTOMATIC, true))
    override var automatic: Boolean
        get() = automaticState
        set(value) {
            automaticState = value
            prefs.edit { putBoolean(KEY_AUTOMATIC, value) }
            if (value) onShown() else jobs.cancelAll()
        }

    private val jobs = app.getSystemService(JobScheduler::class.java)

    /** Call when the app comes on screen. */
    fun onShown() {
        onScreen = true
        jobs.cancel(JOB_LEFT)
        if (!automatic || !isPublished) return
        if (jobs.getPendingJob(JOB_DAILY) == null) {
            schedule(JOB_DAILY) {
                setPeriodic(TimeUnit.DAYS.toMillis(1))
                setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                setPersisted(true)
            }
        }
        val last = checkedAt
        if (last == null || SystemClock.elapsedRealtime() - last > CHECK_AGAIN_MILLIS) check()
    }

    /** Call when the app leaves the screen. */
    fun onHidden() {
        onScreen = false
        // Not right away, because people often come straight back.
        if (automatic && isPublished && stage == UpdateStage.READY) {
            schedule(JOB_LEFT) {
                setMinimumLatency(LEFT_MILLIS)
                setOverrideDeadline(LEFT_LATEST_MILLIS)
            }
        }
    }

    private fun schedule(id: Int, details: JobInfo.Builder.() -> Unit) {
        jobs.schedule(JobInfo.Builder(id, ComponentName(app, UpdateJob::class.java)).apply(details).build())
    }

    /** What to do while nobody is looking. */
    suspend fun runUnseen() {
        if (!automatic || !isPublished) return
        if (stage != UpdateStage.READY) working.withLock { look() }
        if (stage == UpdateStage.READY && canInstallUnseen()) working.withLock { hand(byPerson = false) }
    }

    private fun canInstallUnseen() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !onScreen && !isBusy() &&
        app.packageManager.canRequestPackageInstalls() && prefs.getString(KEY_ASKED, null) != newest

    override fun check() {
        if (working.isLocked) return
        scope.launch { working.withLock { look() } }
    }

    override fun install() {
        if (working.isLocked) return
        scope.launch {
            working.withLock {
                val wanted = release ?: return@withLock
                if (stage != UpdateStage.READY) download(wanted)
                if (stage == UpdateStage.READY) hand(byPerson = true)
            }
        }
    }

    private fun file(release: Release) = File(folder, "${release.sha256}.apk")

    private fun found(release: Release) = when {
        prefs.getString(KEY_REFUSED, null) == release.sha256 -> UpdateStage.REFUSED
        file(release).exists() -> UpdateStage.READY
        else -> UpdateStage.AVAILABLE
    }

    /** Finds the newest version, and downloads it if that is free. */
    private suspend fun look() {
        val before = stage
        // A version that is ready stays on offer while looking for a newer one.
        if (before != UpdateStage.READY) stage = UpdateStage.CHECKING
        val latest = try {
            fetchLatest()
        } catch (_: IOException) {
            stage = if (release != null) before else UpdateStage.FAILED
            return
        }
        checkedAt = SystemClock.elapsedRealtime()
        if (latest?.version?.isNewerThan(version) != true) {
            keep(null)
            stage = UpdateStage.CURRENT
            return
        }
        keep(latest)
        stage = found(latest)
        val free = !app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        if (stage == UpdateStage.AVAILABLE && automatic && isPublished && free) {
            download(latest)
            // Nobody asked for the download, so there is nothing to report.
            if (stage == UpdateStage.FAILED) stage = UpdateStage.AVAILABLE
        }
    }

    private fun keep(latest: Release?) {
        release = latest
        prefs.edit { putString(KEY_RELEASE, latest?.toJson()) }
        val wanted = latest?.let(::file)
        folder.listFiles()?.forEach { if (it != wanted) it.delete() }
    }

    private suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
        val call = client.newCall(request)
        call.timeout().timeout(CHECK_SECONDS, TimeUnit.SECONDS)
        call.execute().use {
            if (!it.isSuccessful) throw IOException("GitHub answered ${it.code}")
            Release.fromGitHub(it.body.string())
        }
    }

    private suspend fun download(wanted: Release) {
        stage = UpdateStage.DOWNLOADING
        stage = try {
            withContext(Dispatchers.IO) { fetch(wanted) }
            if (withContext(Dispatchers.IO) { fits(file(wanted)) }) UpdateStage.READY else refuse(wanted)
        } catch (_: IOException) {
            UpdateStage.FAILED
        } finally {
            // Leaves something to try again if this was cut short.
            if (stage == UpdateStage.DOWNLOADING) stage = UpdateStage.AVAILABLE
        }
    }

    private fun refuse(wanted: Release): UpdateStage {
        file(wanted).delete()
        prefs.edit { putString(KEY_REFUSED, wanted.sha256) }
        return UpdateStage.REFUSED
    }

    private suspend fun fetch(wanted: Release) = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val part = File(folder, "download")
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(wanted.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0L
            part.outputStream().use { out ->
                val input = response.body.byteStream()
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > wanted.size) throw IOException("Too long")
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != wanted.sha256) {
            part.delete()
            throw IOException("Damaged")
        }
        if (!part.renameTo(file(wanted))) throw IOException("Can't rename")
    }

    /** Whether Android would accept [apk] in place of this app. It makes the real check itself. */
    private fun fits(apk: File): Boolean {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val packages = app.packageManager
        val offered = packages.getPackageArchiveInfo(apk.path, signatures) ?: return false
        if (offered.packageName != app.packageName) return false
        if (PackageInfoCompat.getLongVersionCode(offered) <= PackageInfoCompat.getLongVersionCode(installed)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return true
        val mine = packages.getPackageInfo(app.packageName, signatures).signingInfo?.apkContentsSigners
        return offered.signingInfo?.apkContentsSigners?.toSet() == mine?.toSet()
    }

    /** Hands the APK to Android, which answers through [InstallReceiver] or by replacing the app. */
    @SuppressLint("RequestInstallPackagesPolicy") // Only its own updates, and not from a store.
    private suspend fun hand(byPerson: Boolean) {
        val apk = file(release ?: return)
        stage = UpdateStage.INSTALLING
        val installer = app.packageManager.packageInstaller
        try {
            withContext(Dispatchers.IO) {
                // Left over from an earlier try that was never answered.
                for (old in installer.mySessions) installer.abandonSession(old.sessionId)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                params.setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("app", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    // Someone may have opened the app in the meantime.
                    if (!byPerson && withContext(Dispatchers.Main) { onScreen || isBusy() }) {
                        session.abandon()
                        withContext(Dispatchers.Main) { stage = UpdateStage.READY }
                        return@use
                    }
                    session.commit(answerTo(id).intentSender)
                }
            }
        } catch (_: IOException) {
            fail()
        } catch (_: SecurityException) {
            fail()
        }
    }

    private fun fail() {
        release?.let { file(it).delete() }
        stage = UpdateStage.FAILED
    }

    private fun answerTo(session: Int): PendingIntent {
        // Android fills in the answer, so it has to be allowed to change this.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(app, InstallReceiver::class.java)
        return PendingIntent.getBroadcast(app, session, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
    }

    internal fun onAnswer(intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                stage = UpdateStage.READY
                if (onScreen && question != null) {
                    try {
                        app.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                        fail()
                    }
                } else {
                    // This phone wants to ask all the same, so wait for a tap instead of trying every day.
                    prefs.edit { putString(KEY_ASKED, newest) }
                }
            }
            // By now this is the new version.
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> stage = UpdateStage.READY
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                release?.let { stage = refuse(it) }
            else -> fail()
        }
    }

    companion object {
        private const val LATEST = "https://api.github.com/repos/NathanBland/pass-and-play/releases/latest"
        private const val KEY_AUTOMATIC = "automatic"
        private const val KEY_RELEASE = "release"
        private const val KEY_REFUSED = "refused"
        private const val KEY_ASKED = "asked"
        private const val JOB_DAILY = 1
        private const val JOB_LEFT = 2
        private const val LEFT_MILLIS = 60_000L
        private const val LEFT_LATEST_MILLIS = 5 * 60_000L
        private const val CHECK_AGAIN_MILLIS = 6 * 60 * 60_000L
        private const val CHECK_SECONDS = 20L
        private const val DOWNLOAD_MINUTES = 10L
        private const val BUFFER_BYTES = 64 * 1024

        @SuppressLint("StaticFieldLeak") // Only holds the application.
        private var shared: AppUpdates? = null

        /** Call from the main thread. */
        fun of(context: Context): AppUpdates =
            shared ?: AppUpdates(context.applicationContext).also { shared = it }
    }
}

/** Hears from Android how an installation went. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdates.of(context).onAnswer(intent)
}
