package com.furflix.app.data.local.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageBudgetPolicyTest {

    private val mb = 1024L * 1024L
    private val gb = 1024L * mb

    @Test
    fun `auto budget clamps to 25 percent of usable disk within min and max`() {
        assertEquals(
            StorageBudgetPolicy.MIN_AUTO_TOTAL_BYTES,
            StorageBudgetPolicy.effectiveTotalBudgetBytes(0L, 400L * mb)
        )
        assertEquals(
            2L * gb,
            StorageBudgetPolicy.effectiveTotalBudgetBytes(0L, 8L * gb)
        )
        assertEquals(
            StorageBudgetPolicy.MAX_AUTO_TOTAL_BYTES,
            StorageBudgetPolicy.effectiveTotalBudgetBytes(0L, 200L * gb)
        )
    }

    @Test
    fun `db budget respects configured local cache limit and minimum dedicated guarantee`() {
        // Explicit 1 GB limit -> 25% = 256 MB DB ceiling
        assertEquals(256L * mb, StorageBudgetPolicy.effectiveDbBudgetBytes(1L * gb, 64L * gb))
        // Small explicit 100 MB limit -> 25% would be 25 MB, floored to MIN_DB_BUDGET_BYTES (64 MB)
        assertEquals(64L * mb, StorageBudgetPolicy.effectiveDbBudgetBytes(100L * mb, 64L * gb))
        // Very tiny explicit 32 MB limit -> capped to total limit (32 MB)
        assertEquals(32L * mb, StorageBudgetPolicy.effectiveDbBudgetBytes(32L * mb, 64L * gb))
    }

    @Test
    fun `eviction triggers only when db budget or combined local cache limit is exceeded`() {
        val limit = 512L * mb // DB sub-budget = 128 MB

        // 10 MB DB + 400 MB images = 410 MB < 512 MB -> no eviction
        assertFalse(StorageBudgetPolicy.needsDbEviction(10L * mb, 400L * mb, limit, 32L * gb))

        // Tiny 8 MB DB even if image cache is 510 MB -> DB stays untouched (image cache owns eviction)
        assertFalse(StorageBudgetPolicy.needsDbEviction(8L * mb, 510L * mb, limit, 32L * gb))

        // 24 MB DB + 500 MB images = 524 MB > 512 MB -> trigger combined eviction
        assertTrue(StorageBudgetPolicy.needsDbEviction(24L * mb, 500L * mb, limit, 32L * gb))

        // 140 MB DB alone exceeds 128 MB DB sub-budget -> trigger eviction
        assertTrue(StorageBudgetPolicy.needsDbEviction(140L * mb, 0L, limit, 32L * gb))
    }
}
