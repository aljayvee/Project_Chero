package com.chero.autoswipe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.chero.autoswipe.engine.AutoHeatmapResult
import com.chero.autoswipe.engine.GrayscaleImage
import com.chero.autoswipe.engine.ScreenNodeInfo
import com.chero.autoswipe.engine.TapHeatPoint
import com.chero.autoswipe.engine.VisualTargetAction
import com.chero.autoswipe.engine.VisualTargetRule
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

/**
 * Transient in-memory screenshot + auto-heatmap state handed from floating-pill capture
 * (or Gallery import) to the interactive VisualTargetEditorSheet.
 */
data class PendingVisualCapture(
    val bitmap: Bitmap,
    val grayscale: GrayscaleImage,
    val packageName: String,
    val appLabel: String,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val nodes: List<ScreenNodeInfo>,
    val heatmap: AutoHeatmapResult,
    val capturedAtMs: Long
)

/**
 * Offline app-private persistence for saved image-based visual targets, cropped preview PNGs,
 * and real recorded TapHeatPoint history (last 200 taps).
 */
object VisualTargetStore {
    private const val TARGETS_FILE = "visual_targets_v1.dat"
    private const val HEATMAP_FILE = "tap_heatmap_v1.dat"
    private const val PREVIEWS_DIR = "visual_previews"
    private const val MAX_VISUAL_TARGETS = 24
    const val MAX_HEAT_POINTS = 200
    private const val FIELD_SEP = "\u001F"

    fun loadTargets(context: Context): List<VisualTargetRule> {
        val file = File(context.filesDir, TARGETS_FILE)
        if (!file.exists()) return emptyList()
        return try {
            val lines = file.readLines(Charsets.UTF_8)
            lines.mapNotNull { decodeTargetLine(it) }.take(MAX_VISUAL_TARGETS)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveTargets(context: Context, targets: List<VisualTargetRule>) {
        val file = File(context.filesDir, TARGETS_FILE)
        try {
            val encoded = targets.take(MAX_VISUAL_TARGETS).joinToString("\n") { encodeTargetLine(it) }
            file.writeText(encoded, Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    fun savePreviewCrop(
        context: Context,
        targetId: String,
        sourceBitmap: Bitmap,
        centerXFrac: Float,
        centerYFrac: Float,
        boxWidthFrac: Float,
        boxHeightFrac: Float
    ) {
        try {
            val dir = File(context.filesDir, PREVIEWS_DIR).apply { mkdirs() }
            val outFile = File(dir, "$targetId.png")

            val bw = (boxWidthFrac * sourceBitmap.width).toInt().coerceIn(16, sourceBitmap.width)
            val bh = (boxHeightFrac * sourceBitmap.height).toInt().coerceIn(16, sourceBitmap.height)
            val left = ((centerXFrac * sourceBitmap.width) - bw * 0.5f).toInt().coerceIn(0, sourceBitmap.width - bw)
            val top = ((centerYFrac * sourceBitmap.height) - bh * 0.5f).toInt().coerceIn(0, sourceBitmap.height - bh)

            val crop = Bitmap.createBitmap(sourceBitmap, left, top, bw, bh)
            val thumb = Bitmap.createScaledBitmap(crop, 96, 96, true)
            if (crop !== thumb) crop.recycle()
            FileOutputStream(outFile).use { fos ->
                thumb.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            thumb.recycle()
        } catch (_: Throwable) {
        }
    }

    fun loadPreviewBitmap(context: Context, targetId: String): Bitmap? {
        val file = File(File(context.filesDir, PREVIEWS_DIR), "$targetId.png")
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    fun deletePreview(context: Context, targetId: String) {
        try {
            File(File(context.filesDir, PREVIEWS_DIR), "$targetId.png").delete()
        } catch (_: Throwable) {
        }
    }

    fun clearAllPreviews(context: Context) {
        try {
            File(context.filesDir, PREVIEWS_DIR).deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    fun loadTapHeatPoints(context: Context): List<TapHeatPoint> {
        val file = File(context.filesDir, HEATMAP_FILE)
        if (!file.exists()) return emptyList()
        return try {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                val p = line.split(FIELD_SEP)
                if (p.size < 4) return@mapNotNull null
                val x = p[1].toFloatOrNull() ?: return@mapNotNull null
                val y = p[2].toFloatOrNull() ?: return@mapNotNull null
                val ts = p[3].toLongOrNull() ?: return@mapNotNull null
                TapHeatPoint(
                    packageName = p[0],
                    xFrac = x.coerceIn(0f, 1f),
                    yFrac = y.coerceIn(0f, 1f),
                    timestampMs = ts
                )
            }.takeLast(MAX_HEAT_POINTS)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveTapHeatPoints(context: Context, points: List<TapHeatPoint>) {
        val file = File(context.filesDir, HEATMAP_FILE)
        try {
            val encoded = points.takeLast(MAX_HEAT_POINTS).joinToString("\n") { pt ->
                listOf(pt.packageName, pt.xFrac.toString(), pt.yFrac.toString(), pt.timestampMs.toString())
                    .joinToString(FIELD_SEP)
            }
            file.writeText(encoded, Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    private fun encodeTargetLine(rule: VisualTargetRule): String {
        val b64 = Base64.getEncoder()
        val safeLabel = rule.label.replace("\n", " ").replace(FIELD_SEP, " ").trim()
        return listOf(
            "v1",
            rule.id,
            safeLabel,
            rule.packageName.orEmpty(),
            rule.action.name,
            rule.centerXFrac.toString(),
            rule.centerYFrac.toString(),
            rule.boxWidthFrac.toString(),
            rule.boxHeightFrac.toString(),
            rule.mirrorTopCorners.toString(),
            rule.templateWidth.toString(),
            rule.templateHeight.toString(),
            b64.encodeToString(rule.lumaTemplate),
            b64.encodeToString(rule.edgeTemplate),
            rule.matchThreshold.toString(),
            rule.hitCount.toString(),
            rule.createdAtMs.toString()
        ).joinToString(FIELD_SEP)
    }

    private fun decodeTargetLine(line: String): VisualTargetRule? {
        if (line.isBlank()) return null
        val p = line.split(FIELD_SEP)
        if (p.size < 17 || p[0] != "v1") return null
        return try {
            val b64 = Base64.getDecoder()
            val tw = p[10].toInt()
            val th = p[11].toInt()
            val luma = b64.decode(p[12])
            val edge = b64.decode(p[13])
            if (luma.size != tw * th || edge.size != tw * th) return null
            VisualTargetRule(
                id = p[1],
                label = p[2].ifBlank { "Visual button" },
                packageName = p[3].takeIf { it.isNotBlank() },
                action = VisualTargetAction.entries.firstOrNull { it.name == p[4] } ?: VisualTargetAction.TAP_TARGET,
                centerXFrac = p[5].toFloat().coerceIn(0f, 1f),
                centerYFrac = p[6].toFloat().coerceIn(0f, 1f),
                boxWidthFrac = p[7].toFloat().coerceIn(0.03f, 0.5f),
                boxHeightFrac = p[8].toFloat().coerceIn(0.02f, 0.5f),
                mirrorTopCorners = p[9].toBooleanStrictOrNull() ?: false,
                templateWidth = tw,
                templateHeight = th,
                lumaTemplate = luma,
                edgeTemplate = edge,
                matchThreshold = p[14].toFloat().coerceIn(0.55f, 0.96f),
                hitCount = p[15].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                createdAtMs = p[16].toLongOrNull() ?: 0L
            )
        } catch (_: Throwable) {
            null
        }
    }
}
