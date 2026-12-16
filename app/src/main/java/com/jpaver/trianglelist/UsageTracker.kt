package com.jpaver.trianglelist

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * 匿名利用計測ラッパー (Firebase project: my-application-a8ec5 / com.jpaver.myapplication)。
 * 個人データや図面座標は送信せず、出力形式・三角形数レンジ・自動配置トグルのみを記録する。
 * google-services.json プラグイン非依存で初期化するため CI や full フレーバーでも安全に動作する。
 */
object UsageTracker {
    private const val FREE_APP_PACKAGE = "com.jpaver.myapplication"
    private const val FIREBASE_APP_ID = "1:944041443216:android:75ec941c23591db3bbfd15"
    private const val FIREBASE_API_KEY = "AIzaSyCPgALVxvuncEESsna8wRQvrYGDs5YqmMk"
    private const val FIREBASE_PROJECT_ID = "my-application-a8ec5"
    private const val FIREBASE_STORAGE_BUCKET = "my-application-a8ec5.appspot.com"

    @Volatile
    private var analytics: FirebaseAnalytics? = null

    fun init(context: Context) {
        if (analytics != null) return
        if (BuildConfig.APPLICATION_ID != FREE_APP_PACKAGE) return
        runCatching {
            val appCtx = context.applicationContext ?: context
            if (FirebaseApp.getApps(appCtx).isEmpty()) {
                val opts = FirebaseOptions.Builder()
                    .setApplicationId(FIREBASE_APP_ID)
                    .setApiKey(FIREBASE_API_KEY)
                    .setProjectId(FIREBASE_PROJECT_ID)
                    .setStorageBucket(FIREBASE_STORAGE_BUCKET)
                    .build()
                FirebaseApp.initializeApp(appCtx, opts)
            }
            FirebaseAnalytics.getInstance(appCtx).also { fa ->
                fa.setUserProperty("edition", BuildConfig.FLAVOR)
                analytics = fa
            }
        }
    }

    fun logExport(format: String, triangleCount: Int, autoArrange: Boolean) {
        log("export_drawing") {
            putString("format", format)
            putLong("triangle_count", triangleCount.toLong())
            putString("triangle_bucket", bucket(triangleCount))
            putString("auto_arrange", autoArrange.toString())
        }
    }

    fun logAutoArrangeToggle(enabled: Boolean) {
        log("toggle_auto_arrange") {
            putString("enabled", enabled.toString())
        }
    }

    fun logLoadCsv(triangleCount: Int) {
        log("load_csv") {
            putLong("triangle_count", triangleCount.toLong())
            putString("triangle_bucket", bucket(triangleCount))
        }
    }

    internal fun bucket(count: Int): String = when {
        count <= 10 -> "1-10"
        count <= 30 -> "11-30"
        count <= 100 -> "31-100"
        else -> "101+"
    }

    private inline fun log(event: String, fill: Bundle.() -> Unit) {
        val fa = analytics ?: return
        runCatching {
            val bundle = Bundle().apply(fill)
            fa.logEvent(event, bundle)
        }
    }
}
