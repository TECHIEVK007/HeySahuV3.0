package ai.sahu.heysahu
import android.app.Application
import ai.sahu.heysahu.core.CrashJournal
class SahuApp : Application() {
    override fun onCreate() { super.onCreate(); CrashJournal.install(this) }
}
