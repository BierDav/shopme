package at.quickme.shopme

import android.app.Application
import android.content.pm.ApplicationInfo
import io.sentry.android.core.SentryAndroid

class ShopmeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SENTRY_DSN.isBlank()) return
        // Sends crashes and recordings of the screen. Sentry hides all texts in them.
        SentryAndroid.init(this) {
            it.dsn = BuildConfig.SENTRY_DSN
            val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            it.environment = if (debuggable) "development" else "production"
            it.sessionReplay.sessionSampleRate = 1.0
            it.sessionReplay.onErrorSampleRate = 1.0
        }
    }
}
