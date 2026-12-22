package cavesurvey.app

import android.app.Application
import android.os.Environment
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

    /** Written when the app crashes, so the next start opens the recovery screen. */
    val crashMarker: File get() = File(filesDir, "last-crash.txt")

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
