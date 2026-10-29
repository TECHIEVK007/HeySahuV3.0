package ai.sahu.heysahu.core

import ai.sahu.heysahu.BuildConfig

/** No application log payloads or exception messages are emitted in release builds. */
object SahuLog {
    fun i(tag: String, message: String): Int = if (BuildConfig.DEBUG) android.util.Log.i(tag, message) else 0
    fun w(tag: String, message: String): Int = if (BuildConfig.DEBUG) android.util.Log.w(tag, message) else 0
    fun w(tag: String, message: String, error: Throwable?): Int = if (BuildConfig.DEBUG) android.util.Log.w(tag, message, error) else 0
    fun e(tag: String, message: String, error: Throwable?): Int = if (BuildConfig.DEBUG) android.util.Log.e(tag, message, error) else 0
}
