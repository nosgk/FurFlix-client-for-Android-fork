package com.furay.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 顶底栏随滚动显隐：下滚累计越过阈值隐藏、上滚小幅立即唤出。
 * 数据源由调用方提供（当前可见列表的 firstVisibleItemIndex/ScrollOffset），
 * 页面级 key（如选中 tab）变化时复位为可见。
 *
 * ## 切换冷却锁（2026-11-30，修"滑到画廊底部 UI 抽搐"）
 * 顶栏在当前实现里占文档流（Scaffold topBar / 页面头部 Column 里的一行），
 * 显隐切换会让列表视口高度瞬间变化；贴在列表底部时，系统会把 firstVisible
 * ItemIndex/ScrollOffset 改写以重新贴底，这个"被改写的位移"再被方向累计器
 * 当成一次反向滚动 → 立刻切回 → 视口又变 → 再次误判，形成每秒数次的震荡。
 * 切换后 [TOGGLE_COOLDOWN_MS] 内忽略方向累计（位置基线仍照常推进），等布局
 * 回流与动画都结束后再接受新的真实滚动。
 */
class BarsVisibility internal constructor(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    var visible by mutableStateOf(true)
        private set

    private var downAcc = 0
    private var upAcc = 0

    /** 最近一次显隐切换的时刻；冷却窗口内的 update 一律不参与累计。 */
    private var lastToggleAtMs = Long.MIN_VALUE / 2

    internal fun update(dy: Int) {
        if (dy == 0) return
        val now = clockMs()
        if (now - lastToggleAtMs < TOGGLE_COOLDOWN_MS) return
        if (dy > 0) {
            downAcc += dy
            upAcc = 0
        } else {
            upAcc += -dy
            downAcc = 0
        }
        if (downAcc > HIDE_THRESHOLD_PX) {
            visible = false
            downAcc = 0
            lastToggleAtMs = now
        }
        if (upAcc > SHOW_THRESHOLD_PX) {
            visible = true
            upAcc = 0
            lastToggleAtMs = now
        }
    }

    /**
     * 列表已在顶部（index=0 / offset=0）：回弹与视口回流只会产生"反向"位移，
     * 一律按可见处理并清空累计；不占用冷却窗口，避免用户立刻下滚时被卡住。
     */
    internal fun atTop() {
        downAcc = 0
        upAcc = 0
        if (!visible) visible = true
    }

    fun show() {
        visible = true
        downAcc = 0
        upAcc = 0
        lastToggleAtMs = clockMs()
    }

    companion object {
        const val HIDE_THRESHOLD_PX = 140
        const val SHOW_THRESHOLD_PX = 48
        /** 按整项跨页计一步：向下跨项视同一次大幅下滚。 */
        const val INDEX_STEP_PX = HIDE_THRESHOLD_PX + 1
        /**
         * 切换冷却下限。要覆盖：顶/底栏进出动画时长（200ms）+ 列表重新贴底
         * 产生的回流位移事件。取 450ms 留足余量。
         */
        const val TOGGLE_COOLDOWN_MS = 450L
    }
}

/**
 * @param key 列表身份（选中 tab / 视图模式），变化即复位可见
 * @param provider 返回当前列表的 (firstVisibleItemIndex, firstVisibleItemScrollOffset)；
 *                 返回 null（当前 tab 无注册列表）时保持可见
 */
@Composable
fun rememberBarsVisibility(
    key: Any?,
    provider: () -> Pair<Int, Int>?
): BarsVisibility {
    val bars = remember { BarsVisibility() }
    LaunchedEffect(key) {
        bars.show()
        var lastIndex = -1
        var lastOffset = -1
        snapshotFlow { provider() }
            .distinctUntilChanged()
            .collect { pos ->
                if (pos == null) {
                    bars.show()
                    lastIndex = -1
                    lastOffset = -1
                    return@collect
                }
                val (index, offset) = pos
                if (index == 0 && offset <= 0) {
                    // 触顶/回弹：不参与方向判定（旧实现在顶部也可能被回弹误判成下滚而收起）
                    bars.atTop()
                    lastIndex = index
                    lastOffset = offset
                    return@collect
                }
                if (lastIndex >= 0 && (index != lastIndex || offset != lastOffset)) {
                    val dy = when {
                        index > lastIndex -> BarsVisibility.INDEX_STEP_PX
                        index < lastIndex -> -BarsVisibility.SHOW_THRESHOLD_PX * 2
                        else -> offset - lastOffset
                    }
                    bars.update(dy)
                }
                lastIndex = index
                lastOffset = offset
            }
    }
    return bars
}

/**
 * 分支级滚动源注册（自动隐藏栏的数据源）：组合期间把“当前列表的 (index, offset)”
 * 发布给 [register]；离开组合后自动上报 null。
 *
 * 不做显式注销：后来者覆盖注册位，被覆盖/已销毁的源自报 null（活性探测），
 * 两个分支短暂并存（如 Crossfade 过渡）或旧分支晚于新分支注销都不会误清注册。
 * 嵌套列表（“我的”页各子栏目、用户页等）用它向上注册，消灭“部分页面顶底栏
 * 不自动隐藏”的横向不一致。
 */
@Composable
fun LiveScrollSourceEffect(
    register: (((() -> Pair<Int, Int>?)?)) -> Unit,
    source: () -> Pair<Int, Int>
) {
    val activeSource = remember { mutableStateOf<(() -> Pair<Int, Int>)?>(source) }
    activeSource.value = source
    val hooked = remember { { activeSource.value?.invoke() } }
    SideEffect { register(hooked) }
    DisposableEffect(Unit) {
        onDispose { activeSource.value = null }
    }
}
