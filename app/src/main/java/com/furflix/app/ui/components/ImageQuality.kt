package com.furflix.app.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.FilterQuality
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.bitmapConfig
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size
import coil3.size.pxOrElse
import coil3.transform.Transformation
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.utils.BitmapResampler
import com.furflix.app.utils.ResamplePlan
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 图像重采样插值档位（FurRepository.IMAGE_INTERPOLATION_*），由设置页写入、
 * NavGraph 在组合树根部提供。同时驱动 GPU 纹理过滤档位与静态位图 CPU 卷积重采样
 * （[ResampleTransformation] / [ZoomableImageViewer] LOD），无需额外拉取网络字节。
 */
val LocalImageInterpolation = staticCompositionLocalOf { FurRepository.IMAGE_INTERPOLATION_AUTO }

/**
 * 高保真解码开关（FurRepository.imageFidelityFlow）：开启后静态图解码强制
 * ARGB_8888（禁止 RGB_565 色带）+ EXACT 精确采样 + 提升自动解码尺寸至原图（上限 4096px），
 * 消除降采样与低色深带来的细节损失。
 */
val LocalImageFidelity = staticCompositionLocalOf { false }

/**
 * 高保真解码是否应用到缩略图网格（imageFidelityThumbnailsFlow，默认关）。
 * 与 [LocalImageFidelity] 是"总开关 + 子开关"的关系：总开关关着时子开关无意义。
 */
val LocalImageFidelityThumbnails = staticCompositionLocalOf { false }

/**
 * 缩略图实际是否吃高保真：两个开关都打开才算。画廊卡片、用户页速览这类
 * 小图网格统一读它，别在各调用点自己写 `a && b`——规则只有一处才好改。
 */
@androidx.compose.runtime.Composable
fun thumbnailFidelity(): Boolean =
    LocalImageFidelity.current && LocalImageFidelityThumbnails.current

/**
 * 插值档位 → Compose [FilterQuality]：GPU 绘制路径上的采样质量。
 * - AUTO：Medium（双线性 + Mipmap 三线性缩图，兼顾锐度与帧率）
 * - BILINEAR：Low（标准双线性）
 * - BICUBIC / LANCZOS：High（GPU 启用 Skia 三次采样，同时由 CPU 卷积补足真实核函数）
 */
fun imageFilterQuality(mode: Int): FilterQuality = when (mode) {
    FurRepository.IMAGE_INTERPOLATION_BILINEAR -> FilterQuality.Low
    FurRepository.IMAGE_INTERPOLATION_BICUBIC,
    FurRepository.IMAGE_INTERPOLATION_LANCZOS -> FilterQuality.High
    else -> FilterQuality.Medium
}

/** 该档位是否需要 CPU 卷积重采样（三档真实算法才需要；AUTO 交给 GPU）。 */
fun needsCpuResample(mode: Int): Boolean =
    ResamplePlan.isRealAlgorithm(mode)

/**
 * 高保真解码开启时的安全最大位图边长：
 * - 允许原图全像素解码（不因视图尺寸被 inSampleSize 粗降采样）；
 * - 封顶 4096×4096 防止超大图（如 10000×8000）引发 OOM 或 GL 纹理超限。
 */
private val FIDELITY_MAX_BITMAP_SIZE = Size(4096, 4096)

/** 详情页与全屏查看器的有效解码尺寸：开启高保真时自动档升级为原图解码（上限 4096px）。 */
fun effectiveDetailDecodeSize(detailQuality: Int, fidelity: Boolean): Size? = when {
    detailQuality == FurRepository.DETAIL_QUALITY_ORIGINAL -> Size.ORIGINAL
    detailQuality == FurRepository.DETAIL_QUALITY_AUTO -> if (fidelity) Size.ORIGINAL else null
    detailQuality > 0 -> Size(detailQuality, detailQuality)
    else -> if (fidelity) Size.ORIGINAL else null
}

/**
 * 缩略图 CDN 档位协商：当开启「缩略图同步高保真」且清晰度为自动档时，
 * 把目标尺寸适度抬升 1.5×（下限 @400），避免源图本身只拿到 @200 导致高保真无细节可保。
 */
fun negotiateThumbnailUrl(
    thumbnailUrl: String,
    displayWidthPx: Float,
    displayHeightPx: Float,
    quality: Int,
    thumbFidelity: Boolean
): String {
    if (thumbnailUrl.isBlank()) return thumbnailUrl
    val effectiveW = if (thumbFidelity && quality == DynamicThumbnail.TIER_AUTO) {
        maxOf(displayWidthPx * 1.5f, 400f)
    } else {
        displayWidthPx
    }
    val effectiveH = if (thumbFidelity && quality == DynamicThumbnail.TIER_AUTO) {
        maxOf(displayHeightPx * 1.5f, 400f)
    } else {
        displayHeightPx
    }
    return DynamicThumbnail(thumbnailUrl).bestThumbnailUrl(effectiveW, effectiveH, quality)
}

/**
 * Coil 3 真实 CPU 卷积重采样变换器：
 * 在列表缩略图、详情主图、漫画瀑布流等所有静态图解码管线中按用户选择的
 * Bilinear / Bicubic (Catmull-Rom) / Lanczos-3 核函数精确重采样到目标绘制尺寸，
 * 避免仅靠 Android BitmapFactory 粗整数 `inSampleSize` 或 GPU 近似缩图。
 *
 * 动画（GIF / Animated WebP）在 Coil 中以 DrawableImage 产出，不会进入 Bitmap Transformation，
 * 天然零副作用。
 */
class ResampleTransformation(private val algo: Int) : Transformation() {

    override val cacheKey: String = "furflix_resample_v1_algo_$algo"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        if (!ResamplePlan.isRealAlgorithm(algo)) return input
        val srcW = input.width
        val srcH = input.height
        if (srcW <= 1 || srcH <= 1) return input
        if (size == Size.ORIGINAL) return input

        val reqW = size.width.pxOrElse { srcW }.coerceIn(1, MAX_TRANSFORM_DIM)
        val reqH = size.height.pxOrElse { srcH }.coerceIn(1, MAX_TRANSFORM_DIM)
        if (size.width is Dimension.Undefined && size.height is Dimension.Undefined) return input

        // 等比适配目标包围盒（不强行拉伸原图纵横比）
        val scale = when {
            size.width is Dimension.Pixels && size.height is Dimension.Pixels ->
                min(reqW.toFloat() / srcW, reqH.toFloat() / srcH)
            size.width is Dimension.Pixels -> reqW.toFloat() / srcW
            size.height is Dimension.Pixels -> reqH.toFloat() / srcH
            else -> 1f
        }.coerceIn(0.05f, MAX_UPSCALE_RATIO)

        val outW = (srcW * scale).roundToInt().coerceIn(1, MAX_TRANSFORM_DIM)
        val outH = (srcH * scale).roundToInt().coerceIn(1, MAX_TRANSFORM_DIM)

        // 尺寸几乎一致（±2px）时直通，省掉无意义的卷积耗时
        if (kotlin.math.abs(outW - srcW) <= 2 && kotlin.math.abs(outH - srcH) <= 2) {
            return input
        }
        // 源像素面积过大时放弃单帧整图 CPU 卷积（超大原图放大由 ZoomableImageViewer LOD 瓦片接管）
        if (srcW.toLong() * srcH.toLong() > MAX_CPU_SRC_PIXELS) {
            return input
        }

        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            input.config == Bitmap.Config.HARDWARE
        val readable = if (isHardware) {
            runCatching { input.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return input
        } else {
            input
        }

        return try {
            BitmapResampler.resample(
                src = readable,
                srcLeft = 0,
                srcTop = 0,
                srcWidth = readable.width,
                srcHeight = readable.height,
                outWidth = outW,
                outHeight = outH,
                algo = algo
            ) ?: input
        } finally {
            if (readable !== input) {
                readable.recycle()
            }
        }
    }

    companion object {
        private const val MAX_TRANSFORM_DIM = 2048
        private const val MAX_UPSCALE_RATIO = 3.0f
        private const val MAX_CPU_SRC_PIXELS = 4096L * 4096L
    }
}

/**
 * 把高保真解码落到具体请求上：强制 ARGB_8888 全色深 + 禁用 RGB_565 量化 + EXACT 精确采样
 * + 禁用硬件位图（保证像素可读以便卷积重采样）+ 放宽位图上限至 4096px。
 */
fun coil3.request.ImageRequest.Builder.applyFidelity(enabled: Boolean): coil3.request.ImageRequest.Builder =
    if (!enabled) this
    else bitmapConfig(Bitmap.Config.ARGB_8888)
        .allowRgb565(false)
        .precision(Precision.EXACT)
        .allowHardware(false)
        .maxBitmapSize(FIDELITY_MAX_BITMAP_SIZE)

/**
 * 图片请求统一装饰：高保真解码 + 显式尺寸档位 + CPU 卷积插值变换。
 */
fun coil3.request.ImageRequest.Builder.applyImageQuality(
    fidelity: Boolean,
    size: Size? = null,
    interpolation: Int = FurRepository.IMAGE_INTERPOLATION_AUTO
): coil3.request.ImageRequest.Builder {
    applyFidelity(fidelity)
    if (size != null) size(size)
    if (needsCpuResample(interpolation) && size != Size.ORIGINAL) {
        allowHardware(false)
        transformations(ResampleTransformation(interpolation))
    }
    return this
}

/** 为内存缓存键追加保真与插值后缀，确保切换设置后立即命中对应画质而非复用旧缓存图。 */
fun imageQualityMemoryKey(baseKey: String, fidelity: Boolean, interpolation: Int): String =
    "$baseKey|f=${if (fidelity) 1 else 0}|i=$interpolation"
