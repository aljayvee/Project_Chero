package com.chero.autoswipe.service

import android.media.AudioManager

/**
 * Pure-Kotlin state decision for safe temporary ad audio muting so JVM unit tests can verify
 * that Chero never unmutes a phone that was already muted by the user and always restores
 * media volume when an ad ends or monitoring stops.
 */
enum class AdAudioMuteAction {
    NONE,
    MUTE,
    UNMUTE
}

class AdAudioMutePolicy {
    var mutedByChero: Boolean = false
        private set

    fun decide(wantMute: Boolean, isSystemStreamAlreadyMuted: Boolean): AdAudioMuteAction {
        return if (wantMute) {
            if (mutedByChero || isSystemStreamAlreadyMuted) {
                AdAudioMuteAction.NONE
            } else {
                mutedByChero = true
                AdAudioMuteAction.MUTE
            }
        } else {
            if (mutedByChero) {
                mutedByChero = false
                AdAudioMuteAction.UNMUTE
            } else {
                AdAudioMuteAction.NONE
            }
        }
    }

    fun forceRestore(): AdAudioMuteAction {
        return if (mutedByChero) {
            mutedByChero = false
            AdAudioMuteAction.UNMUTE
        } else {
            AdAudioMuteAction.NONE
        }
    }
}

/**
 * Safely mutes STREAM_MUSIC during unskippable video ads when the user opts into "Mute video ads",
 * and guarantees unmuting as soon as the ad clears, monitoring pauses, screen turns off, or service destroys.
 */
class AdAudioMuter(
    private val audioManagerProvider: () -> AudioManager?
) {
    private val lock = Any()
    private val policy = AdAudioMutePolicy()

    val isMutedByChero: Boolean
        get() = synchronized(lock) { policy.mutedByChero }

    fun sync(wantMute: Boolean): Boolean {
        val am = audioManagerProvider() ?: return false
        val action = synchronized(lock) {
            val alreadyMuted = try {
                am.isStreamMute(AudioManager.STREAM_MUSIC)
            } catch (_: Throwable) {
                false
            }
            policy.decide(wantMute = wantMute, isSystemStreamAlreadyMuted = alreadyMuted)
        }
        applyAction(am, action)
        return isMutedByChero
    }

    fun restoreIfMuted() {
        val am = audioManagerProvider()
        val action = synchronized(lock) { policy.forceRestore() }
        if (am != null) {
            applyAction(am, action)
        }
    }

    private fun applyAction(am: AudioManager, action: AdAudioMuteAction) {
        when (action) {
            AdAudioMuteAction.MUTE -> {
                try {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                } catch (_: Throwable) {
                }
            }
            AdAudioMuteAction.UNMUTE -> {
                try {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                } catch (_: Throwable) {
                }
            }
            AdAudioMuteAction.NONE -> Unit
        }
    }
}
