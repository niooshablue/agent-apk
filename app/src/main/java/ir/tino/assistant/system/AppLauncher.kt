package ir.tino.assistant.system

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import ir.tino.assistant.util.PersianText

data class AppOpenResult(val opened: Boolean, val label: String)

/**
 * Opens an installed app by its Persian or English name.
 * Must be called from an IO dispatcher.
 */
class AppLauncher(private val context: Context) {

    private val appContext = context.applicationContext

    // Common Persian names mapped to package names. The launcher label search below
    // also handles apps that are installed under a different visible name.
    private val aliases: List<Pair<List<String>, List<String>>> = listOf(
        listOf("تلگرام", "تلگرم", "telegram") to listOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.telegram.plus",
            "org.thunderdog.challegram"
        ),
        listOf("واتساپ", "واتس اپ", "whatsapp") to listOf("com.whatsapp", "com.whatsapp.w4b"),
        listOf("اینستاگرام", "اینستا", "instagram") to listOf("com.instagram.android"),
        listOf("یوتیوب", "youtube") to listOf("com.google.android.youtube"),
        listOf("جیمیل", "gmail") to listOf("com.google.android.gm"),
        listOf("کروم", "chrome") to listOf("com.android.chrome"),
        listOf("گوگل مپ", "نقشه", "maps") to listOf("com.google.android.apps.maps"),
        listOf("تنظیمات", "settings") to listOf("com.android.settings")
    )

    fun open(rawQuery: String): AppOpenResult {
        val query = PersianText.normalize(rawQuery)
            .removePrefix("برنامه ")
            .removePrefix("اپ ")
            .removePrefix("اپلیکیشن ")
            .trim()
        if (query.isBlank()) return AppOpenResult(false, rawQuery.trim())

        for ((names, packages) in aliases) {
            val matched = names.any { alias ->
                alias == query ||
                    (alias.length >= 3 && query.contains(alias)) ||
                    (query.length >= 3 && alias.contains(query))
            }
            if (!matched) continue
            for (pkg in packages) {
                if (launchPackage(pkg)) {
                    return AppOpenResult(true, labelOf(pkg) ?: rawQuery.trim())
                }
            }
        }

        val best = findLauncherApp(query) ?: return AppOpenResult(false, rawQuery.trim())
        val packageName = best.activityInfo.packageName
        val className = best.activityInfo.name
        val label = runCatching { best.loadLabel(appContext.packageManager).toString() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: rawQuery.trim()
        val launched = runCatching {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(packageName, className)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
        return AppOpenResult(launched, label)
    }

    private fun launchPackage(packageName: String): Boolean {
        val launchIntent = runCatching { appContext.packageManager.getLaunchIntentForPackage(packageName) }
            .getOrNull() ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            appContext.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    private fun labelOf(packageName: String): String? {
        return runCatching {
            val info = appContext.packageManager.getApplicationInfo(packageName, 0)
            appContext.packageManager.getApplicationLabel(info).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun findLauncherApp(query: String): ResolveInfo? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching {
            appContext.packageManager.queryIntentActivities(intent, 0)
        }.getOrDefault(emptyList())
        val compactQuery = query.replace(" ", "")
        if (compactQuery.isBlank()) return null
        val packageManager = appContext.packageManager
        var best: ResolveInfo? = null
        var bestScore = 0
        var bestCount = 0
        for (activity in activities) {
            val label = runCatching { activity.loadLabel(packageManager).toString() }.getOrNull() ?: continue
            val normalizedLabel = PersianText.normalize(label).replace(" ", "")
            if (normalizedLabel.isBlank()) continue
            val score = when {
                normalizedLabel == compactQuery -> 100
                compactQuery.length >= 3 && normalizedLabel.contains(compactQuery) -> 92
                normalizedLabel.length >= 3 && compactQuery.contains(normalizedLabel) -> 88
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                best = activity
                bestCount = 1
            } else if (score == bestScore && score > 0) {
                bestCount++
            }
        }
        return if (bestScore >= 80 && bestCount == 1) best else null
    }
}
