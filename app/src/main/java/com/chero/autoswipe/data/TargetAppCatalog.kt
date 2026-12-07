package com.chero.autoswipe.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class TargetAppPreset(
    val id: String,
    val displayName: String,
    val packages: Set<String>,
    val defaultProfile: AppActionProfile = AppActionProfile.SWIPE_AND_TAP
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isPreset: Boolean
)

data class ResolvedTargetApp(
    val packageName: String,
    val label: String
)

object TargetAppCatalog {

    val presets: List<TargetAppPreset> = listOf(
        TargetAppPreset(
            id = "tiktok",
            displayName = "TikTok",
            packages = CheroSettings.DEFAULT_TIKTOK_PACKAGES,
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "dramabox",
            displayName = "DramaBox",
            packages = setOf("com.storymatrix.drama"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "reelshort",
            displayName = "ReelShort",
            packages = setOf("com.newleaf.app.android.victor"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "shortmax",
            displayName = "ShortMax",
            packages = setOf("com.shorttv.android"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "goodshort",
            displayName = "GoodShort",
            packages = setOf("com.newreading.goodreels"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "flickreels",
            displayName = "FlickReels",
            packages = setOf("com.farsighted.flickreels"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "youtube",
            displayName = "YouTube",
            packages = setOf("com.google.android.youtube"),
            defaultProfile = AppActionProfile.AUTO
        ),
        TargetAppPreset(
            id = "facebook",
            displayName = "Facebook",
            packages = setOf("com.facebook.katana", "com.facebook.lite"),
            defaultProfile = AppActionProfile.AUTO
        ),
        TargetAppPreset(
            id = "instagram",
            displayName = "Instagram",
            packages = setOf("com.instagram.android"),
            defaultProfile = AppActionProfile.SWIPE_AND_TAP
        ),
        TargetAppPreset(
            id = "bilibili",
            displayName = "Bilibili",
            packages = setOf("com.bstar.intl", "tv.danmaku.bili", "com.bilibili.app.in"),
            defaultProfile = AppActionProfile.TAP_ONLY
        ),
        TargetAppPreset(
            id = "iqiyi",
            displayName = "iQIYI",
            packages = setOf("com.iqiyi.i18n", "com.qiyi.video"),
            defaultProfile = AppActionProfile.TAP_ONLY
        ),
        TargetAppPreset(
            id = "wetv",
            displayName = "WeTV",
            packages = setOf("com.tencent.qqlivei18n"),
            defaultProfile = AppActionProfile.TAP_ONLY
        ),
        TargetAppPreset(
            id = "viu",
            displayName = "Viu",
            packages = setOf("com.vuclip.viu"),
            defaultProfile = AppActionProfile.TAP_ONLY
        ),
        TargetAppPreset(
            id = "loklok",
            displayName = "Loklok",
            packages = setOf("com.loklok.video", "com.artem.scotepio", "com.darmiu.folasia"),
            defaultProfile = AppActionProfile.TAP_ONLY
        )
    )

    private val knownPackageLabels: Map<String, String> = mapOf(
        "com.zhiliaoapp.musically" to "TikTok",
        "com.ss.android.ugc.trill" to "TikTok",
        "com.zhiliaoapp.musically.go" to "TikTok Lite",
        "com.ss.android.ugc.trill.go" to "TikTok Lite",
        "com.ss.android.ugc.aweme" to "Douyin",
        "com.storymatrix.drama" to "DramaBox",
        "com.newleaf.app.android.victor" to "ReelShort",
        "com.shorttv.android" to "ShortMax",
        "com.newreading.goodreels" to "GoodShort",
        "com.farsighted.flickreels" to "FlickReels",
        "com.google.android.youtube" to "YouTube",
        "com.instagram.android" to "Instagram",
        "com.facebook.katana" to "Facebook",
        "com.facebook.lite" to "Facebook Lite",
        "com.bstar.intl" to "Bilibili",
        "tv.danmaku.bili" to "Bilibili",
        "com.bilibili.app.in" to "Bilibili",
        "com.iqiyi.i18n" to "iQIYI",
        "com.qiyi.video" to "iQIYI",
        "com.tencent.qqlivei18n" to "WeTV",
        "com.vuclip.viu" to "Viu",
        "com.loklok.video" to "Loklok",
        "com.artem.scotepio" to "Loklok",
        "com.darmiu.folasia" to "Loklok"
    )

    private val defaultProfileByPackage: Map<String, AppActionProfile> = buildMap {
        for (preset in presets) {
            for (pkg in preset.packages) {
                put(pkg, preset.defaultProfile)
            }
        }
    }

    /**
     * Returns the safe default action profile for [packageName]:
     * - TikTok / short-drama / Instagram -> SWIPE_AND_TAP
     * - YouTube / Facebook (hybrid long video + Shorts/Reels) -> AUTO
     * - Long-form streaming apps (Bilibili, iQIYI, WeTV, Viu, Loklok) and unknown apps -> TAP_ONLY
     */
    fun defaultActionProfile(packageName: String): AppActionProfile {
        if (packageName.isBlank()) return AppActionProfile.SWIPE_AND_TAP
        return defaultProfileByPackage[packageName] ?: AppActionProfile.TAP_ONLY
    }

    private val socialShortsPackages: Set<String> = setOf(
        "com.google.android.youtube",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.instagram.android"
    )

    private val longFormPackages: Set<String> = setOf(
        "com.bstar.intl", "tv.danmaku.bili", "com.bilibili.app.in",
        "com.iqiyi.i18n", "com.qiyi.video",
        "com.tencent.qqlivei18n",
        "com.vuclip.viu",
        "com.loklok.video", "com.artem.scotepio", "com.darmiu.folasia"
    )

    /**
     * Which auto-next features apply in [packageName]:
     * - YouTube / Facebook / Instagram -> SOCIAL_SHORTS (Shorts auto-swipe, only in Ads + Ep + Shorts)
     * - Long-form streaming apps -> LONG_FORM
     * - TikTok, short-drama apps and apps the user added themselves -> SHORT_DRAMA (episode auto-next)
     */
    fun contentCategory(packageName: String): AppContentCategory = when (packageName) {
        in socialShortsPackages -> AppContentCategory.SOCIAL_SHORTS
        in longFormPackages -> AppContentCategory.LONG_FORM
        else -> AppContentCategory.SHORT_DRAMA
    }

    fun resolveConfiguredProfile(packageName: String, settings: CheroSettings): AppActionProfile {
        if (packageName.isBlank()) return AppActionProfile.SWIPE_AND_TAP
        return settings.appActionProfiles[packageName] ?: defaultActionProfile(packageName)
    }

    private val allPresetPackages: Set<String> = presets.flatMap { it.packages }.toHashSet()

    fun loadLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val ownPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        } catch (_: Throwable) {
            emptyList()
        }

        val byPkg = LinkedHashMap<String, InstalledAppInfo>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == ownPkg || pkg in byPkg) continue
            val rawLabel = try {
                ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            } catch (_: Throwable) {
                ""
            }
            val label = rawLabel.ifEmpty { knownPackageLabels[pkg] ?: pkg.substringAfterLast('.') }
            byPkg[pkg] = InstalledAppInfo(
                packageName = pkg,
                label = label,
                isPreset = pkg in allPresetPackages
            )
        }
        return byPkg.values.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isPreset }
                .thenBy { it.label.lowercase() }
        )
    }

    fun resolveAppLabel(context: Context, packageName: String): String {
        if (packageName.isBlank()) return "target app"
        knownPackageLabels[packageName]?.let { return it }
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString().trim().ifEmpty {
                packageName.substringAfterLast('.')
            }
        } catch (_: Throwable) {
            packageName.substringAfterLast('.')
        }
    }

    fun resolvePrimaryTargetApp(
        context: Context,
        settings: CheroSettings
    ): ResolvedTargetApp? {
        val pm = context.packageManager
        val candidates = buildList {
            if (settings.lastActiveTargetPackage.isNotBlank() &&
                settings.targetPackages.contains(settings.lastActiveTargetPackage)
            ) {
                add(settings.lastActiveTargetPackage)
            }
            // Prefer installed TikTok variants next if still targeted
            for (pkg in listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically")) {
                if (settings.targetPackages.contains(pkg)) add(pkg)
            }
            // Then curated presets in order
            for (preset in presets) {
                for (pkg in preset.packages) {
                    if (settings.targetPackages.contains(pkg)) add(pkg)
                }
            }
            addAll(settings.targetPackages)
        }.distinct()

        for (pkg in candidates) {
            val launch = try {
                pm.getLaunchIntentForPackage(pkg)
            } catch (_: Throwable) {
                null
            }
            if (launch != null) {
                return ResolvedTargetApp(
                    packageName = pkg,
                    label = resolveAppLabel(context, pkg)
                )
            }
        }
        return null
    }

    fun summarizeSelectedApps(context: Context, settings: CheroSettings): String {
        if (settings.targetPackages.isEmpty()) return "None selected"
        val distinctLabels = settings.targetPackages
            .map { resolveAppLabel(context, it) }
            .distinct()
        return when {
            distinctLabels.isEmpty() -> "None selected"
            distinctLabels.size == 1 -> distinctLabels.first()
            else -> "${distinctLabels.first()} + ${distinctLabels.size - 1} more"
        }
    }

    fun launchTargetApp(context: Context, settings: CheroSettings): ResolvedTargetApp? {
        val target = resolvePrimaryTargetApp(context, settings) ?: return null
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(target.packageName)
        } catch (_: Throwable) {
            null
        } ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            target
        } catch (_: Throwable) {
            null
        }
    }
}
