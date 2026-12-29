package at.quickme.shopme

import android.app.Application
import android.content.pm.ApplicationInfo
import io.sentry.android.core.SentryAndroid

private const val SENTRY_DSN = "https://bef8f9f0a6a0175213fc6b67199737cd@sentry.quickme.at/77"

class ShopmeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Sends crashes and recordings of the screen. Sentry hides all texts in them.
        SentryAndroid.init(this) {
            it.dsn = SENTRY_DSN
            val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            it.environment = if (debuggable) "development" else "production"
            it.sessionReplay.sessionSampleRate = 1.0
            it.sessionReplay.onErrorSampleRate = 1.0
        }
    }
}
