/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass.backdrop

import androidx.annotation.FloatRange
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.DefaultCameraDistance
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.util.fastCoerceAtMost
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerCompositingStrategy

internal fun DrawScope.recordLayer(
    node: DelegatableNode,
    layer: GraphicsLayer,
    size: IntSize = this.size.toIntSize(),
    block: DrawScope.() -> Unit
) {
    if (size.width <= 0 || size.height <= 0) return
    val density = node.requireDensity()
    layer.record(size) {
        val prevDensity = drawContext.density
        drawContext.density = density
        try {
            this.block()
        } finally {
            drawContext.density = prevDensity
        }
    }
}

internal fun Canvas.clipOutline(outline: Outline, path: Path?) {
    when (outline) {
        is Outline.Rectangle -> clipRect(outline.rect)
        is Outline.Rounded -> {
            if (path != null) {
                path.rewind()
                path.addRoundRect(outline.roundRect)
                clipPath(path)
            }
        }
        is Outline.Generic -> clipPath(outline.path)
    }
}

@Immutable
internal class ShapeProvider(val shapeBlock: () -> Shape) {

    private var cachedShape: Shape? = null
    private var cachedOutline: Outline? = null
    private var cachedSize: Size = Size.Unspecified
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedDensity: Float? = null

    val innerShape: Shape
        get() = shapeBlock()

    val shape: Shape = CachedShape(this)

    private fun resolveOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val currentShape = shapeBlock()
        if (cachedShape != currentShape) {
            cachedShape = currentShape
            cachedOutline = null
        }
        val outline = cachedOutline
        if (outline == null || cachedSize != size || cachedLayoutDirection != layoutDirection || cachedDensity != density.density) {
            cachedSize = size
            cachedLayoutDirection = layoutDirection
            cachedDensity = density.density
            return currentShape.createOutline(size, layoutDirection, density).also {
                cachedOutline = it
            }
        }
        return outline
    }

    private class CachedShape(private val provider: ShapeProvider) : Shape {
        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density
        ): Outline = provider.resolveOutline(size, layoutDirection, density)

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CachedShape) return false
            return provider == other.provider
        }

        override fun hashCode(): Int = provider.hashCode()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShapeProvider) return false
        return shapeBlock == other.shapeBlock
    }

    override fun hashCode(): Int = shapeBlock.hashCode()
}

internal class InverseLayerScope : GraphicsLayerScope {

    override var size: Size = Size.Unspecified
    override var density: Float = 1f
    override var fontScale: Float = 1f

    override var scaleX: Float = 1f
    override var scaleY: Float = 1f
    override var alpha: Float = 1f
    override var translationX: Float = 0f
    override var translationY: Float = 0f
    override var shadowElevation: Float = 0f
    override var ambientShadowColor: Color = DefaultShadowColor
    override var spotShadowColor: Color = DefaultShadowColor
    override var rotationX: Float = 0f
    override var rotationY: Float = 0f
    override var rotationZ: Float = 0f
    override var cameraDistance: Float = DefaultCameraDistance
    override var transformOrigin: TransformOrigin = TransformOrigin.Center
    override var shape: Shape = RectangleShape
    override var clip: Boolean = false
    override var renderEffect: RenderEffect? = null
    override var blendMode: BlendMode = BlendMode.SrcOver
    override var colorFilter: ColorFilter? = null
    override var compositingStrategy: CompositingStrategy = CompositingStrategy.Auto

    private var matrix: Matrix? = null

    fun DrawTransform.inverseTransform(
        density: Density,
        layerBlock: GraphicsLayerScope.() -> Unit
    ) {
        this@InverseLayerScope.size = size
        this@InverseLayerScope.density = density.density
        fontScale = density.fontScale

        layerBlock()

        inverseTransformAtTopLeft(
            rotationZ = rotationZ,
            scaleX = scaleX,
            scaleY = scaleY
        )
    }

    fun reset() {
        size = Size.Unspecified
        density = 1f
        fontScale = 1f
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
        translationX = 0f
        translationY = 0f
        shadowElevation = 0f
        ambientShadowColor = DefaultShadowColor
        spotShadowColor = DefaultShadowColor
        rotationX = 0f
        rotationY = 0f
        rotationZ = 0f
        cameraDistance = DefaultCameraDistance
        transformOrigin = TransformOrigin.Center
        shape = RectangleShape
        clip = false
        renderEffect = null
        blendMode = BlendMode.SrcOver
        colorFilter = null
        compositingStrategy = CompositingStrategy.Auto
        matrix = null
    }

    private fun DrawTransform.inverseTransformAtTopLeft(
        rotationZ: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f
    ) {
        if (rotationZ == 0f) {
            if (scaleX != 0f && scaleY != 0f) {
                scale(1f / scaleX, 1f / scaleY, Offset.Zero)
            }
            return
        }

        val currentMatrix = matrix ?: Matrix().also { matrix = it }
        if (currentMatrix.values.size < 16) return

        val rz = rotationZ * (PI / 180.0)
        val rsz = sin(rz).toFloat()
        val rcz = cos(rz).toFloat()

        val a00 = rcz * scaleX
        val a01 = rsz * scaleY
        val a10 = -rsz * scaleX
        val a11 = rcz * scaleY

        val det = a00 * a11 - a01 * a10
        if (det == 0f) return
        val invDet = 1f / det
        currentMatrix[0, 0] = a11 * invDet
        currentMatrix[0, 1] = -a01 * invDet
        currentMatrix[1, 0] = -a10 * invDet
        currentMatrix[1, 1] = a00 * invDet

        transform(currentMatrix)
    }
}

// ── Specular Rim Highlight ───────────────────────────────────────────────────────────────

@Immutable
data class Highlight(
    val width: Dp = 0.5f.dp,
    val blurRadius: Dp = width / 2f,
    @param:FloatRange(from = 0.0, to = 1.0) val alpha: Float = 1f,
    val style: HighlightStyle = HighlightStyle.Default
) {
    companion object {
        @Stable val Default: Highlight = Highlight()
        @Stable val Ambient: Highlight = Highlight(style = HighlightStyle.Ambient)
        @Stable val Plain: Highlight = Highlight(style = HighlightStyle.Plain)
    }
}

@Immutable
interface HighlightStyle {
    val color: Color
    val blendMode: BlendMode

    fun DrawScope.createShader(
        shape: Shape,
        runtimeShaderCache: RuntimeShaderCache
    ): GlassRuntimeShader?

    @Immutable
    data class Plain(
        override val color: Color = Color.White.copy(alpha = 0.38f),
        override val blendMode: BlendMode = BlendMode.Plus
    ) : HighlightStyle {
        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): GlassRuntimeShader? = null
    }

    @Immutable
    data class Default(
        override val color: Color = Color.White.copy(alpha = 0.5f),
        override val blendMode: BlendMode = BlendMode.Plus,
        val angle: Float = 45f,
        @param:FloatRange(from = 0.0) val falloff: Float = 1f
    ) : HighlightStyle {
        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): GlassRuntimeShader? {
            if (!isRuntimeShaderSupported()) return null
            return runtimeShaderCache.obtainRuntimeShader("DefaultHighlight", DefaultHighlightShaderString).apply {
                setFloatUniform("size", size.width, size.height)
                setFloatUniform("cornerRadii", getHighlightCornerRadii(shape))
                setColorUniform("color", color.copy(alpha = 1f))
                setFloatUniform("angle", angle * (PI / 180f).toFloat())
                setFloatUniform("falloff", falloff)
            }
        }
    }

    @Immutable
    data class Ambient(
        @param:FloatRange(from = 0.0, to = 1.0) val intensity: Float = 0.38f
    ) : HighlightStyle {
        override val color: Color = Color.White.copy(alpha = intensity)
        override val blendMode: BlendMode = DrawScope.DefaultBlendMode

        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): GlassRuntimeShader? {
            if (!isRuntimeShaderSupported()) return null
            return runtimeShaderCache.obtainRuntimeShader("AmbientHighlight", AmbientHighlightShaderString).apply {
                setFloatUniform("size", size.width, size.height)
                setFloatUniform("cornerRadii", getHighlightCornerRadii(shape))
                setFloatUniform("angle", 45f * (PI / 180f).toFloat())
                setFloatUniform("falloff", 1f)
            }
        }
    }

    companion object {
        @Stable val Default: Default = Default()
        @Stable val Ambient: Ambient = Ambient()
        @Stable val Plain: Plain = Plain()
    }
}

private fun DrawScope.getHighlightCornerRadii(shape: Shape): FloatArray {
    val maxRadius = size.minDimension / 2f
    val cornerShape = shape as? CornerBasedShape ?: return FloatArray(4) { maxRadius }
    val isLtr = layoutDirection == LayoutDirection.Ltr
    val topLeft = if (isLtr) cornerShape.topStart.toPx(size, this) else cornerShape.topEnd.toPx(size, this)
    val topRight = if (isLtr) cornerShape.topEnd.toPx(size, this) else cornerShape.topStart.toPx(size, this)
    val bottomRight = if (isLtr) cornerShape.bottomEnd.toPx(size, this) else cornerShape.bottomStart.toPx(size, this)
    val bottomLeft = if (isLtr) cornerShape.bottomStart.toPx(size, this) else cornerShape.bottomEnd.toPx(size, this)
    return floatArrayOf(
        topLeft.fastCoerceAtMost(maxRadius),
        topRight.fastCoerceAtMost(maxRadius),
        bottomRight.fastCoerceAtMost(maxRadius),
        bottomLeft.fastCoerceAtMost(maxRadius)
    )
}

internal class HighlightElement(
    val shapeProvider: ShapeProvider,
    val highlight: () -> Highlight?
) : ModifierNodeElement<HighlightNode>() {

    override fun create(): HighlightNode = HighlightNode(shapeProvider, highlight)

    override fun update(node: HighlightNode) {
        node.shapeProvider = shapeProvider
        node.highlight = highlight
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassHighlight"
        properties["shapeProvider"] = shapeProvider
        properties["highlight"] = highlight
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HighlightElement) return false
        return shapeProvider == other.shapeProvider && highlight == other.highlight
    }

    override fun hashCode(): Int = 31 * shapeProvider.hashCode() + highlight.hashCode()
}

internal class HighlightNode(
    var shapeProvider: ShapeProvider,
    var highlight: () -> Highlight?
) : DrawModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean = false

    private var highlightLayer: GraphicsLayer? = null
    private val paint = Paint().apply { style = PaintingStyle.Stroke }
    private var clipPath: Path? = null
    private val runtimeShaderCache = RuntimeShaderCacheImpl()

    private var recordedOutline: Outline? = null
    private var recordedSize: IntSize = IntSize.Zero
    private var recordedHighlight: Highlight? = null
    private var recordedDensity: Float = 0f

    override fun ContentDrawScope.draw() {
        val currentHighlight = highlight()
        if (currentHighlight == null || currentHighlight.width.value <= 0f || currentHighlight.alpha <= 0.001f) {
            drawContent()
            return
        }

        drawContent()

        val layer = highlightLayer ?: return
        if (size.width <= 0f || size.height <= 0f) return

        val safeSize = IntSize(ceil(size.width).toInt() + 2, ceil(size.height).toInt() + 2)
        val outline = shapeProvider.shape.createOutline(size, layoutDirection, this)
        val path = if (outline is Outline.Rounded) {
            clipPath ?: Path().also { clipPath = it }
        } else {
            null
        }

        layer.alpha = currentHighlight.alpha.coerceIn(0f, 1f)
        layer.blendMode = currentHighlight.style.blendMode
        if (outline != recordedOutline || safeSize != recordedSize || currentHighlight != recordedHighlight || density != recordedDensity) {
            recordedOutline = outline
            recordedSize = safeSize
            recordedHighlight = currentHighlight
            recordedDensity = density
            configurePaint(currentHighlight)
            layer.record(safeSize) {
                translate(1f, 1f) {
                    val canvas = drawContext.canvas
                    canvas.save()
                    canvas.clipOutline(outline, path)
                    canvas.drawOutline(outline, paint)
                    canvas.restore()
                }
            }
        }

        translate(-1f, -1f) {
            drawLayer(layer)
        }
    }

    override fun onAttach() {
        highlightLayer = requireGraphicsContext().createGraphicsLayer().apply {
            compositingStrategy = LayerCompositingStrategy.Offscreen
        }
    }

    override fun onDetach() {
        highlightLayer?.let {
            requireGraphicsContext().releaseGraphicsLayer(it)
            highlightLayer = null
        }
        clipPath = null
        recordedOutline = null
        recordedHighlight = null
        runtimeShaderCache.clear()
    }

    private fun DrawScope.configurePaint(highlight: Highlight) {
        paint.color = highlight.style.color
        paint.strokeWidth = ceil(highlight.width.toPx().fastCoerceAtMost(size.minDimension / 2f)) * 2f
        paint.setBlurRadius(highlight.blurRadius.toPx())
        if (isRuntimeShaderSupported()) {
            val shader = with(highlight.style) {
                createShader(shape = shapeProvider.innerShape, runtimeShaderCache = runtimeShaderCache)
            }
            paint.setGlassRuntimeShader(shader)
        }
    }
}

// ── Drop Shadow & Inner Shadow ───────────────────────────────────────────────────────────

@Immutable
data class Shadow(
    val radius: Dp = 24f.dp,
    val offset: DpOffset = DpOffset(0f.dp, radius / 6f),
    val color: Color = Color.Black.copy(alpha = 0.1f),
    @param:FloatRange(from = 0.0, to = 1.0) val alpha: Float = 1f,
    val blendMode: BlendMode = DrawScope.DefaultBlendMode
) {
    companion object {
        @Stable val Default: Shadow = Shadow()
    }
}

@Immutable
data class InnerShadow(
    val radius: Dp = 24f.dp,
    val offset: DpOffset = DpOffset(0f.dp, radius),
    val color: Color = Color.Black.copy(alpha = 0.15f),
    @param:FloatRange(from = 0.0, to = 1.0) val alpha: Float = 1f,
    val blendMode: BlendMode = DrawScope.DefaultBlendMode
)

private val ShadowMaskPaint = Paint().apply {
    blendMode = BlendMode.Clear
}

internal class ShadowElement(
    val shapeProvider: ShapeProvider,
    val shadow: () -> Shadow?
) : ModifierNodeElement<ShadowNode>() {

    override fun create(): ShadowNode = ShadowNode(shapeProvider, shadow)

    override fun update(node: ShadowNode) {
        node.shapeProvider = shapeProvider
        node.shadow = shadow
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassShadow"
        properties["shapeProvider"] = shapeProvider
        properties["shadow"] = shadow
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShadowElement) return false
        return shapeProvider == other.shapeProvider && shadow == other.shadow
    }

    override fun hashCode(): Int = 31 * shapeProvider.hashCode() + shadow.hashCode()
}

internal class ShadowNode(
    var shapeProvider: ShapeProvider,
    var shadow: () -> Shadow?
) : DrawModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean = false

    private var shadowLayer: GraphicsLayer? = null
    private val paint = Paint()

    private var recordedOutline: Outline? = null
    private var recordedSize: IntSize = IntSize.Zero
    private var recordedShadow: Shadow? = null
    private var recordedDensity: Float = 0f

    override fun ContentDrawScope.draw() {
        val currentShadow = shadow()
        if (currentShadow == null || currentShadow.alpha <= 0.001f || size.width <= 0f || size.height <= 0f) {
            drawContent()
            return
        }

        val layer = shadowLayer
        if (layer != null) {
            val radius = currentShadow.radius.toPx()
            val offsetX = currentShadow.offset.x.toPx()
            val offsetY = currentShadow.offset.y.toPx()
            val blurPad = ceil(radius * 2.5f + 4f)
            val padLeft = blurPad + maxOf(0f, -offsetX)
            val padTop = blurPad + maxOf(0f, -offsetY)
            val padRight = blurPad + maxOf(0f, offsetX)
            val padBottom = blurPad + maxOf(0f, offsetY)
            val shadowSize = IntSize(
                ceil(size.width + padLeft + padRight).toInt(),
                ceil(size.height + padTop + padBottom).toInt()
            )
            val outline = shapeProvider.shape.createOutline(size, layoutDirection, this)

            layer.alpha = currentShadow.alpha.coerceIn(0f, 1f)
            layer.blendMode = currentShadow.blendMode
            if (outline != recordedOutline || shadowSize != recordedSize || currentShadow != recordedShadow || density != recordedDensity) {
                recordedOutline = outline
                recordedSize = shadowSize
                recordedShadow = currentShadow
                recordedDensity = density
                paint.color = currentShadow.color
                paint.setBlurRadius(radius)
                layer.record(shadowSize) {
                    translate(padLeft + offsetX, padTop + offsetY) {
                        val canvas = drawContext.canvas
                        canvas.drawOutline(outline, paint)
                        canvas.translate(-offsetX, -offsetY)
                        canvas.drawOutline(outline, ShadowMaskPaint)
                        canvas.translate(offsetX, offsetY)
                    }
                }
            }

            translate(-padLeft, -padTop) {
                drawLayer(layer)
            }
        }

        drawContent()
    }

    override fun onAttach() {
        shadowLayer = requireGraphicsContext().createGraphicsLayer().apply {
            compositingStrategy = LayerCompositingStrategy.Offscreen
        }
    }

    override fun onDetach() {
        shadowLayer?.let {
            requireGraphicsContext().releaseGraphicsLayer(it)
            shadowLayer = null
        }
        recordedOutline = null
        recordedShadow = null
    }
}

internal class InnerShadowElement(
    val shapeProvider: ShapeProvider,
    val shadow: () -> InnerShadow?
) : ModifierNodeElement<InnerShadowNode>() {

    override fun create(): InnerShadowNode = InnerShadowNode(shapeProvider, shadow)

    override fun update(node: InnerShadowNode) {
        node.shapeProvider = shapeProvider
        node.shadow = shadow
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassInnerShadow"
        properties["shapeProvider"] = shapeProvider
        properties["shadow"] = shadow
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is InnerShadowElement) return false
        return shapeProvider == other.shapeProvider && shadow == other.shadow
    }

    override fun hashCode(): Int = 31 * shapeProvider.hashCode() + shadow.hashCode()
}

internal class InnerShadowNode(
    var shapeProvider: ShapeProvider,
    var shadow: () -> InnerShadow?
) : DrawModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean = false

    private var shadowLayer: GraphicsLayer? = null
    private val paint = Paint()
    private var clipPath: Path? = null
    private var prevRadius: Float = Float.NaN
    private var recordedOutline: Outline? = null
    private var recordedSize: Size = Size.Unspecified
    private var recordedShadow: InnerShadow? = null
    private var recordedDensity: Float = 0f

    override fun ContentDrawScope.draw() {
        drawContent()

        if (!isRenderEffectSupported()) return
        val currentShadow = shadow() ?: return
        if (currentShadow.alpha <= 0.001f || size.width <= 0f || size.height <= 0f) return

        val layer = shadowLayer ?: return
        val radius = currentShadow.radius.toPx()
        val offsetX = currentShadow.offset.x.toPx()
        val offsetY = currentShadow.offset.y.toPx()

        val outline = shapeProvider.shape.createOutline(size, layoutDirection, this)
        val path = if (outline is Outline.Rounded) {
            clipPath ?: Path().also { clipPath = it }
        } else {
            null
        }

        layer.alpha = currentShadow.alpha.coerceIn(0f, 1f)
        layer.blendMode = currentShadow.blendMode
        if (prevRadius != radius) {
            layer.renderEffect = if (radius > 0f) {
                BlurEffect(radius, radius, TileMode.Decal)
            } else {
                null
            }
            prevRadius = radius
        }
        if (outline != recordedOutline || size != recordedSize || currentShadow != recordedShadow || density != recordedDensity) {
            recordedOutline = outline
            recordedSize = size
            recordedShadow = currentShadow
            recordedDensity = density
            paint.color = currentShadow.color
            layer.record {
                val canvas = drawContext.canvas
                canvas.save()
                canvas.clipOutline(outline, path)
                canvas.drawOutline(outline, paint)
                canvas.translate(offsetX, offsetY)
                canvas.drawOutline(outline, ShadowMaskPaint)
                canvas.translate(-offsetX, -offsetY)
                canvas.restore()
            }
        }

        val canvas = drawContext.canvas
        canvas.save()
        canvas.clipOutline(outline, path)
        drawLayer(layer)
        canvas.restore()
    }

    override fun onAttach() {
        shadowLayer = requireGraphicsContext().createGraphicsLayer().apply {
            compositingStrategy = LayerCompositingStrategy.Offscreen
        }
    }

    override fun onDetach() {
        shadowLayer?.let {
            requireGraphicsContext().releaseGraphicsLayer(it)
            shadowLayer = null
        }
        clipPath = null
        prevRadius = Float.NaN
        recordedOutline = null
        recordedSize = Size.Unspecified
        recordedShadow = null
        recordedDensity = 0f
    }
}
