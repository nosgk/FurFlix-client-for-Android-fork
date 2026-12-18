package com.furflix.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeSwipeBackLogicTest {

    @Test
    fun detectEdgeIdentifiesLeftRightAndRejectsCenterOrTinyContainer() {
        assertEquals(SwipeEdge.LEFT, EdgeSwipeBackLogic.detectEdge(startX = 0f, containerWidth = 1080f, edgeWidthPx = 80f))
        assertEquals(SwipeEdge.LEFT, EdgeSwipeBackLogic.detectEdge(startX = 80f, containerWidth = 1080f, edgeWidthPx = 80f))
        assertNull(EdgeSwipeBackLogic.detectEdge(startX = 200f, containerWidth = 1080f, edgeWidthPx = 80f))
        assertEquals(SwipeEdge.RIGHT, EdgeSwipeBackLogic.detectEdge(startX = 1000f, containerWidth = 1080f, edgeWidthPx = 80f))
        assertEquals(SwipeEdge.RIGHT, EdgeSwipeBackLogic.detectEdge(startX = 1080f, containerWidth = 1080f, edgeWidthPx = 80f))
        assertNull(EdgeSwipeBackLogic.detectEdge(startX = 40f, containerWidth = 120f, edgeWidthPx = 80f))
    }

    @Test
    fun horizontalInwardCapturesWhileVerticalScrollAndOutwardDragAbort() {
        val slop = 24f
        assertTrue(EdgeSwipeBackLogic.shouldCapture(SwipeEdge.LEFT, totalDx = 48f, totalDy = 10f, touchSlopPx = slop))
        assertTrue(EdgeSwipeBackLogic.shouldCapture(SwipeEdge.RIGHT, totalDx = -48f, totalDy = 10f, touchSlopPx = slop))

        // Vertical scroll near edge must NOT capture horizontal back
        assertFalse(EdgeSwipeBackLogic.shouldCapture(SwipeEdge.LEFT, totalDx = 30f, totalDy = 40f, touchSlopPx = slop))
        assertTrue(EdgeSwipeBackLogic.shouldAbort(SwipeEdge.LEFT, totalDx = 12f, totalDy = 36f, touchSlopPx = slop))

        // Outward drag aborts immediately
        assertTrue(EdgeSwipeBackLogic.shouldAbort(SwipeEdge.LEFT, totalDx = -30f, totalDy = 0f, touchSlopPx = slop))
        assertTrue(EdgeSwipeBackLogic.shouldAbort(SwipeEdge.RIGHT, totalDx = 30f, totalDy = 0f, touchSlopPx = slop))
    }

    @Test
    fun triggerThresholdSupportsDistanceAndFastFling() {
        val trigger = 200f
        val minFling = 1500f

        assertTrue(EdgeSwipeBackLogic.shouldTriggerBack(inwardPx = 200f, triggerDistancePx = trigger, inwardVelocityPxPerSec = 0f, minFlingVelocityPxPerSec = minFling))
        assertTrue(EdgeSwipeBackLogic.shouldTriggerBack(inwardPx = 100f, triggerDistancePx = trigger, inwardVelocityPxPerSec = 1800f, minFlingVelocityPxPerSec = minFling))
        assertFalse(EdgeSwipeBackLogic.shouldTriggerBack(inwardPx = 100f, triggerDistancePx = trigger, inwardVelocityPxPerSec = 400f, minFlingVelocityPxPerSec = minFling))
        assertFalse(EdgeSwipeBackLogic.shouldTriggerBack(inwardPx = 40f, triggerDistancePx = trigger, inwardVelocityPxPerSec = 2500f, minFlingVelocityPxPerSec = minFling))
    }

    @Test
    fun progressClampsSafely() {
        assertEquals(0f, EdgeSwipeBackLogic.progress(-10f, 100f), 1e-4f)
        assertEquals(0.5f, EdgeSwipeBackLogic.progress(50f, 100f), 1e-4f)
        assertEquals(1.35f, EdgeSwipeBackLogic.progress(500f, 100f), 1e-4f)
    }
}
