package com.chero.autoswipe.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomHandPoseStoreTest {

    @Test
    fun roundTripsOrientationAndDecodesLegacyPosesWithoutOrientation() {
        val sig = listOf(0.5f, 0.9f, 0.95f, 0.85f, 0.7f, 0.4f, 0.3f, 0.25f, 0.2f, 0.8f)
        val withOrient = CustomHandPose(
            id = "pose_orient",
            name = "Tilted Pose",
            action = SwitchAction.VOLUME_UP,
            signature = sig,
            createdAtMs = 123_456L,
            orientationDx = 0.6f,
            orientationDy = -0.8f
        )
        val legacy = CustomHandPose(
            id = "pose_legacy",
            name = "Legacy Pose",
            action = SwitchAction.NEXT_VIDEO,
            signature = sig,
            createdAtMs = 100_000L
        )

        val encoded = CustomHandPoseStore.encode(listOf(withOrient, legacy))
        val decoded = CustomHandPoseStore.decode(encoded)

        assertEquals(2, decoded.size)
        assertEquals("pose_orient", decoded[0].id)
        assertEquals(0.6f, decoded[0].orientationDx!!, 0.0001f)
        assertEquals(-0.8f, decoded[0].orientationDy!!, 0.0001f)

        assertEquals("pose_legacy", decoded[1].id)
        assertNull(decoded[1].orientationDx)
        assertNull(decoded[1].orientationDy)
    }
}
