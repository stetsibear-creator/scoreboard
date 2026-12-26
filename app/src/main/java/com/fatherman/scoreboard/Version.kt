package com.fatherman.scoreboard

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Which version is installed and which is the newest. Build 45 is v 4.5. */
object Version {
    private const val REPO = "stetsibear-creator/scoreboard"

    fun name(build: Int) = "v ${build / 10}.${build % 10}"

    fun download(build: Int) =
        "https://github.com/$REPO/releases/download/latest/Scoreboard-v${build / 10}.${build % 10}.apk"

    fun old(mine: Int, newest: Int) = newest > mine

    fun label(mine: Int, newest: Int) =
        if (old(mine, newest)) "${name(mine)} / ${name(newest)} (Old version)" else name(mine)

    @Suppress("DEPRECATION")
    fun mine(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode

    private fun saved(ctx: Context) = ctx.getSharedPreferences("version", Context.MODE_PRIVATE)

    fun newest(ctx: Context) = saved(ctx).getInt("newest", 0)

    /** [changed] runs, on another thread, if a different newest version is found. */
    fun check(ctx: Context, changed: () -> Unit) {
        val app = ctx.applicationContext
        thread {
            try {
                val link = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                link.connectTimeout = 8000
                link.readTimeout = 8000
                link.setRequestProperty("User-Agent", "Scoreboard")
                try {
                    if (link.responseCode != 200) return@thread
                    val title = JSONObject(link.inputStream.bufferedReader().readText()).getString("name")
                    val found = Regex("build (\\d+)\\s*$").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: return@thread
                    if (found != newest(app)) {
                        saved(app).edit().putInt("newest", found).apply()
                        changed()
                    }
                } finally {
                    link.disconnect()
                }
            } catch (_: Exception) {
                // Offline: the last one found is still shown.
            }
        }
    }
}
