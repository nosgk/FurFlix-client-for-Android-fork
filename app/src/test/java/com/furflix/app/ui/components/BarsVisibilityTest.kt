package com.furflix.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 顶底栏滚动显隐的纯逻辑回归：
 *  - 下滚累计越过隐藏阈值才收起，上滚越过来回阈值才唤出；
 *  - 切换后的冷却窗口必须吞掉"布局回流伪装成的反向滚动"，否则列表贴底时
 *    会形成 hide→视口变→show→视口变→hide 的抽搐死循环（2026-11-30 实测）。
 */
class BarsVisibilityTest {

    private var now = 0L
    private val bars = BarsVisibility(clockMs = { now })

    @Test
    fun `down scroll hides only after hide threshold`() {
        now = 1_000L
        bars.update(BarsVisibility.HIDE_THRESHOLD_PX - 1)
        assertTrue(bars.visible)

        bars.update(BarsVisibility.HIDE_THRESHOLD_PX)
        assertFalse(bars.visible)
    }

    @Test
    fun `up scroll shows again after cooldown elapses`() {
        now = 1_000L
        bars.update(BarsVisibility.HIDE_THRESHOLD_PX + 20)
        assertFalse(bars.visible)

        now += BarsVisibility.TOGGLE_COOLDOWN_MS
        bars.update(-(BarsVisibility.SHOW_THRESHOLD_PX + 1))
        assertTrue(bars.visible)
    }

    @Test
    fun `toggle cooldown absorbs viewport reflow that looks like reverse scroll`() {
        now = 1_000L
        bars.update(BarsVisibility.HIDE_THRESHOLD_PX + 20)
        assertFalse(bars.visible)

        // 顶栏收起 → 列表视口变高 → 贴底位置被系统改写 → 位置源回报"上滚一大步"。
        // 冷却期内必须忽略，否则立刻切回可见，再触发下一次回流。
        now += 60L
        bars.update(-BarsVisibility.SHOW_THRESHOLD_PX * 2)
        assertFalse("回流位移不得在冷却窗口内翻转可见性", bars.visible)

        // 冷却结束后同样的上滚是真实用户动作，应当生效
        now += BarsVisibility.TOGGLE_COOLDOWN_MS
        bars.update(-BarsVisibility.SHOW_THRESHOLD_PX - 1)
        assertTrue(bars.visible)
    }

    @Test
    fun `at top restores visibility immediately`() {
        now = 1_000L
        bars.update(BarsVisibility.HIDE_THRESHOLD_PX + 20)
        assertFalse(bars.visible)

        bars.atTop()
        assertTrue("触顶/回弹必须按可见处理", bars.visible)
    }
}
