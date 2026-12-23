/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass.backdrop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toIntSize

interface Backdrop {
    val isCoordinatesDependent: Boolean

    fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)? = null
    )
}

@Stable
fun emptyBackdrop(): Backdrop = EmptyBackdrop

@Immutable
private object EmptyBackdrop : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        // Intentionally blank: outside any backdrop host, glass shows tint & highlight only.
    }
}

@Composable
fun rememberCanvasBackdrop(
    onDraw: DrawScope.() -> Unit
): Backdrop = remember(onDraw) { CanvasBackdrop(onDraw) }

@Immutable
private class CanvasBackdrop(
    val onDraw: DrawScope.() -> Unit
) : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        onDraw()
    }
}

@Composable
fun rememberBackdrop(
    backdrop: Backdrop,
    onDraw: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit
): Backdrop = remember(backdrop, onDraw) { DelegatedBackdrop(backdrop, onDraw) }

@Immutable
private class DelegatedBackdrop(
    val backdrop: Backdrop,
    val onDraw: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit
) : Backdrop {
    override val isCoordinatesDependent: Boolean = backdrop.isCoordinatesDependent

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        onDraw { with(backdrop) { drawBackdrop(density, coordinates, layerBlock) } }
    }
}

@Composable
fun rememberCombinedBackdrop(
    backdrop1: Backdrop,
    backdrop2: Backdrop
): Backdrop = remember(backdrop1, backdrop2) { Combined2Backdrops(backdrop1, backdrop2) }

@Immutable
private class Combined2Backdrops(
    val backdrop1: Backdrop,
    val backdrop2: Backdrop
) : Backdrop {
    override val isCoordinatesDependent: Boolean =
        backdrop1.isCoordinatesDependent || backdrop2.isCoordinatesDependent

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        with(backdrop1) { drawBackdrop(density, coordinates, layerBlock) }
        with(backdrop2) { drawBackdrop(density, coordinates, layerBlock) }
    }
}

internal val DefaultOnDraw: ContentDrawScope.() -> Unit = { drawContent() }

@Composable
fun rememberLayerBackdrop(
    graphicsLayer: GraphicsLayer = rememberGraphicsLayer(),
    onDraw: ContentDrawScope.() -> Unit = DefaultOnDraw,
    staticKey: Any? = null
): LayerBackdrop {
    return remember(graphicsLayer, onDraw) {
        // Use Auto (RenderNode display list) rather than Offscreen FBO: avoids nested full-screen
        // GPU texture exhaustion / black-screen frames during NavHost transitions & HorizontalPager.
        graphicsLayer.compositingStrategy = CompositingStrategy.Auto
        LayerBackdrop(graphicsLayer, onDraw, isStatic = staticKey != null, staticKey = staticKey)
    }.also { backdrop ->
        if (staticKey != null && backdrop.staticKey != staticKey) {
            backdrop.staticKey = staticKey
            backdrop.staticDirty = true
            backdrop.staticRevision++
        }
    }
}

@Stable
class LayerBackdrop internal constructor(
    val graphicsLayer: GraphicsLayer,
    internal val onDraw: ContentDrawScope.() -> Unit,
    internal val isStatic: Boolean = false,
    internal var staticKey: Any? = null
) : Backdrop {

    override val isCoordinatesDependent: Boolean = true

    internal var layerCoordinates: LayoutCoordinates? by mutableStateOf(null)

    /** Dirty tracking for static backdrops (e.g. ambient mesh) so scroll frames skip re-recording. */
    internal var staticDirty: Boolean = true
    internal var staticRevision: Int = 0
    internal var lastRecordedWidth: Float = -1f
    internal var lastRecordedHeight: Float = -1f

    /**
     * Re-entrancy guard: guarantees a glass surface accidentally placed inside a layer
     * cannot recursively draw the very GraphicsLayer currently being recorded, eliminating
     * Android RenderThread self-reference crashes.
     */
    internal var isRecording: Boolean = false

    private var inverseLayerScope: InverseLayerScope? = null

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        if (isRecording) return
        val targetCoords = coordinates ?: return
        val sourceCoords = layerCoordinates ?: return
        if (!targetCoords.isAttached || !sourceCoords.isAttached) return
        // Structural RenderNode cycle prevention: if target is inside (or equal to) this
        // backdrop's own layer subtree, sampling graphicsLayer would form a cycle in HWUI's
        // RenderNode tree on partial invalidation (crashing RenderNode::prepareTreeImpl).
        if (isDescendantOrSelf(targetCoords, sourceCoords)) return
        if (graphicsLayer.isReleased || graphicsLayer.size.width <= 0 || graphicsLayer.size.height <= 0) return

        withTransform({
            if (layerBlock != null) {
                with(obtainInverseLayerScope()) { inverseTransform(density, layerBlock) }
            }
            val offset = try {
                sourceCoords.localPositionOf(targetCoords)
            } catch (_: IllegalArgumentException) {
                targetCoords.positionInWindow() - sourceCoords.positionInWindow()
            } catch (_: IllegalStateException) {
                targetCoords.positionInWindow() - sourceCoords.positionInWindow()
            }
            translate(-offset.x, -offset.y)
        }) {
            drawLayer(graphicsLayer)
        }
    }

    private fun obtainInverseLayerScope(): InverseLayerScope {
        return inverseLayerScope?.apply { reset() }
            ?: InverseLayerScope().also { inverseLayerScope = it }
    }

    private fun isDescendantOrSelf(node: LayoutCoordinates, ancestor: LayoutCoordinates): Boolean {
        var cur: LayoutCoordinates? = node
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parentLayoutCoordinates
        }
        return false
    }
}

fun Modifier.layerBackdrop(backdrop: LayerBackdrop): Modifier =
    this then LayerBackdropElement(backdrop, backdrop.staticRevision)

private class LayerBackdropElement(
    val backdrop: LayerBackdrop,
    val staticRevision: Int
) : ModifierNodeElement<LayerBackdropNode>() {

    override fun create(): LayerBackdropNode = LayerBackdropNode(backdrop)

    override fun update(node: LayerBackdropNode) {
        if (node.backdrop != backdrop) {
            node.backdrop.layerCoordinates = null
            node.backdrop = backdrop
        }
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "layerBackdrop"
        properties["backdrop"] = backdrop
        properties["staticRevision"] = staticRevision
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LayerBackdropElement) return false
        return backdrop == other.backdrop && staticRevision == other.staticRevision
    }

    override fun hashCode(): Int = 31 * backdrop.hashCode() + staticRevision
}

private class LayerBackdropNode(
    var backdrop: LayerBackdrop
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    override fun ContentDrawScope.draw() {
        val intSize = size.toIntSize()
        if (intSize.width <= 0 || intSize.height <= 0) {
            drawContent()
            return
        }
        val layer = backdrop.graphicsLayer
        if (layer.isReleased || backdrop.isRecording) {
            drawContent()
            return
        }
        val sizeChanged = backdrop.lastRecordedWidth != size.width || backdrop.lastRecordedHeight != size.height
        val needsRecord = !backdrop.isStatic || backdrop.staticDirty || sizeChanged ||
            layer.size.width <= 0 || layer.size.height <= 0

        if (backdrop.onDraw === DefaultOnDraw) {
            var recordedOk = !needsRecord && layer.size.width > 0 && layer.size.height > 0
            if (needsRecord) {
                backdrop.isRecording = true
                try {
                    recordLayer(this@LayerBackdropNode, layer, intSize) { this@draw.drawContent() }
                    backdrop.lastRecordedWidth = size.width
                    backdrop.lastRecordedHeight = size.height
                    backdrop.staticDirty = false
                    recordedOk = !layer.isReleased && layer.size.width > 0 && layer.size.height > 0
                } catch (_: Throwable) {
                    recordedOk = false
                } finally {
                    backdrop.isRecording = false
                }
            }
            if (recordedOk) {
                drawLayer(layer)
            } else {
                drawContent()
            }
        } else {
            drawContent()
            if (needsRecord) {
                backdrop.isRecording = true
                try {
                    recordLayer(this@LayerBackdropNode, layer, intSize) { backdrop.onDraw(this@draw) }
                    backdrop.lastRecordedWidth = size.width
                    backdrop.lastRecordedHeight = size.height
                    backdrop.staticDirty = false
                } catch (_: Throwable) {
                    // Best-effort secondary backdrop capture; primary content already drawn above.
                } finally {
                    backdrop.isRecording = false
                }
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (isAttached && coordinates.isAttached && backdrop.layerCoordinates !== coordinates) {
            backdrop.layerCoordinates = coordinates
        }
    }

    override fun onDetach() {
        backdrop.layerCoordinates = null
    }
}
