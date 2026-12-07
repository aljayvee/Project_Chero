package com.chero.autoswipe.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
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
    val createdAtMs: Long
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
        val arr = JSONArray()
        for (pose in poses.take(MAX_POSES)) {
            if (pose.signature.size != SIGNATURE_SIZE) continue
            val sigArr = JSONArray()
            for (v in pose.signature) {
                sigArr.put(v.toDouble())
            }
            val obj = JSONObject().apply {
                put("id", pose.id)
                put("name", pose.name)
                put("action", pose.action.name)
                put("signature", sigArr)
                put("createdAtMs", pose.createdAtMs)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<CustomHandPose> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<CustomHandPose>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val actionName = obj.optString("action", "")
                val action = SwitchAction.entries.firstOrNull { it.name == actionName } ?: SwitchAction.NONE
                val sigArr = obj.optJSONArray("signature") ?: continue
                if (id.isEmpty() || name.isEmpty() || sigArr.length() != SIGNATURE_SIZE) continue
                val sig = ArrayList<Float>(SIGNATURE_SIZE)
                var valid = true
                for (j in 0 until SIGNATURE_SIZE) {
                    val v = sigArr.optDouble(j, Double.NaN)
                    if (v.isNaN() || v.isInfinite()) {
                        valid = false
                        break
                    }
                    sig.add(v.toFloat())
                }
                if (valid) {
                    out.add(
                        CustomHandPose(
                            id = id,
                            name = name,
                            action = action,
                            signature = sig,
                            createdAtMs = obj.optLong("createdAtMs", 0L)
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
