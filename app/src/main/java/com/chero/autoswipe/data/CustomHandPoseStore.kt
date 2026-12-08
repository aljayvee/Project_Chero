package com.chero.autoswipe.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream

/**
 * User-recorded custom hand pose stored locally on-device as a compact, scale- and
 * position-invariant 10-float signature extracted from MediaPipe 3D hand landmarks.
 */
data class CustomHandPose(
    val id: String,
    val name: String,
    val action: SwitchAction,
    val signature: List<Float>,
    val createdAtMs: Long,
    val orientationDx: Float? = null,
    val orientationDy: Float? = null
)

object CustomHandPoseStore {
    private const val FILE_NAME = "custom_hand_poses_v1.json"
    const val MAX_POSES = 12
    const val SIGNATURE_SIZE = 10

    fun loadPoses(context: Context): List<CustomHandPose> {
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))
        val raw = try {
            file.readFully().toString(Charsets.UTF_8)
        } catch (_: Throwable) {
            return emptyList()
        }
        return decode(raw)
    }

    fun savePoses(context: Context, poses: List<CustomHandPose>) {
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, FILE_NAME))
        if (poses.isEmpty()) {
            file.delete()
            return
        }
        val bytes = encode(poses.take(MAX_POSES)).toByteArray(Charsets.UTF_8)
        var stream: FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (_: Throwable) {
            if (stream != null) file.failWrite(stream)
        }
    }

    fun encode(poses: List<CustomHandPose>): String {
        val list = ArrayList<Map<String, Any?>>(poses.size.coerceAtMost(MAX_POSES))
        for (pose in poses.take(MAX_POSES)) {
            if (pose.signature.size != SIGNATURE_SIZE) continue
            val map = LinkedHashMap<String, Any?>(7)
            map["id"] = pose.id
            map["name"] = pose.name
            map["action"] = pose.action.name
            map["signature"] = pose.signature.map { it.toDouble() }
            map["createdAtMs"] = pose.createdAtMs
            val dx = pose.orientationDx
            val dy = pose.orientationDy
            if (dx != null && dy != null && dx.isFinite() && dy.isFinite()) {
                map["orientationDx"] = dx.toDouble()
                map["orientationDy"] = dy.toDouble()
            }
            list.add(map)
        }
        return RulePackSerializer.toJson(list)
    }

    fun decode(raw: String?): List<CustomHandPose> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = RulePackSerializer.parseJson(raw) as? List<*> ?: return emptyList()
            val out = ArrayList<CustomHandPose>(arr.size)
            for (item in arr) {
                val obj = item as? Map<*, *> ?: continue
                val id = (obj["id"] as? String)?.trim().orEmpty()
                val name = (obj["name"] as? String)?.trim().orEmpty()
                val actionName = (obj["action"] as? String).orEmpty()
                val action = SwitchAction.entries.firstOrNull { it.name == actionName } ?: SwitchAction.NONE
                val sigList = obj["signature"] as? List<*> ?: continue
                if (id.isEmpty() || name.isEmpty() || sigList.size != SIGNATURE_SIZE) continue
                val sig = ArrayList<Float>(SIGNATURE_SIZE)
                var valid = true
                for (j in 0 until SIGNATURE_SIZE) {
                    val num = (sigList[j] as? Number)?.toDouble() ?: Double.NaN
                    if (!num.isFinite()) {
                        valid = false
                        break
                    }
                    sig.add(num.toFloat())
                }
                if (valid) {
                    val rawDx = (obj["orientationDx"] as? Number)?.toDouble() ?: Double.NaN
                    val rawDy = (obj["orientationDy"] as? Number)?.toDouble() ?: Double.NaN
                    val hasOrientation = rawDx.isFinite() && rawDy.isFinite()
                    val createdAtMs = (obj["createdAtMs"] as? Number)?.toLong() ?: 0L
                    out.add(
                        CustomHandPose(
                            id = id,
                            name = name,
                            action = action,
                            signature = sig,
                            createdAtMs = createdAtMs,
                            orientationDx = if (hasOrientation) rawDx.toFloat() else null,
                            orientationDy = if (hasOrientation) rawDy.toFloat() else null
                        )
                    )
                }
            }
            out.take(MAX_POSES)
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
