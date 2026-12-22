package cavesurvey.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Environment
import cavesurvey.core.survex.Cavern
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

class CaveSurveyApp : Application() {

    lateinit var model: AppModel
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashMarker()
        model = AppModel(this)
    }

    /**
     * Every survey lives in Documents/CaveSurvey, one folder each. Android keeps Documents/
     * when the app is removed, and any file manager or computer can open it.
     */
    val surveyRoot: File
        get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "CaveSurvey")

    /**
     * Survex's cavern. Android installs it beside the app's libraries as libcavern.so, the one
     * place an app may run a program from. Its message file is copied out of the app on first
     * use. Runs work in the app's cache, never in Documents/CaveSurvey.
     */
    fun makeCavern(): Cavern {
        val messages = File(noBackupFilesDir, "survex")
        try {
            installSurvexMessages(messages)
        } catch (_: Exception) {
            // Cavern reports the missing file itself, and the app carries on without it.
        }
        return Cavern(
            executable = File(applicationInfo.nativeLibraryDir, "libcavern.so"),
            messageDir = messages,
            workRoot = File(cacheDir, "cavern"),
            appVersion = BuildConfig.VERSION_NAME,
        )
    }

    private fun installSurvexMessages(dir: File) {
        val bytes = assets.open("survex/en.msg").use { it.readBytes() }
        val target = File(dir, "en.msg")
        if (target.isFile && target.readBytes().contentEquals(bytes)) return
        dir.mkdirs()
        val tmp = File(dir, "en.msg.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** Written when the app crashes, so the next start opens the recovery screen. */
    val crashMarker: File get() = File(filesDir, "last-crash.txt")

    /**
     * Whether the app may open every file in shared storage. On Android 11 and later that
     * takes All files access, which the person turns on in Android settings; without it the
     * app can't open survey files an earlier install made. Tests replace this.
     */
    var allFilesAccess: () -> FileAccess = {
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> FileAccess.NOT_NEEDED
            Environment.isExternalStorageManager() -> FileAccess.GRANTED
            else -> FileAccess.NOT_GRANTED
        }
    }

    /**
     * Whether the screen may turn sideways with the device. Off by default: the app stays
     * upright (portrait) until the person turns this on from the Surveys screen.
     */
    var allowSideways: Boolean
        get() = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("allow_sideways", false)
        set(v) { getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("allow_sideways", v).apply() }

    /**
     * Whether the shot list shows splay rows. On by default; one setting for every survey.
     * Only the list changes: splays are still saved, counted, drawn and exported.
     */
    var showSplays: Boolean
        get() = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("show_splays", true)
        set(v) { getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("show_splays", v).apply() }

    /** Set when the person says Not now to All files access, so start-up asks only once. */
    var accessDeclined: Boolean
        get() = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("access_declined", false)
        set(v) { getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("access_declined", v).apply() }

    /**
     * The folder picked for SD card backups (a Storage Access Framework tree), or null when
     * backups are off. See CardBackupController.
     */
    var cardTree: String?
        get() = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("card_tree", null)
        set(v) { getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("card_tree", v).apply() }

    private fun installCrashMarker() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                crashMarker.writeText("${Instant.now()} on ${thread.name}\n$sw")
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}

enum class FileAccess { NOT_NEEDED, GRANTED, NOT_GRANTED }

private const val PREFS = "cave-survey"
