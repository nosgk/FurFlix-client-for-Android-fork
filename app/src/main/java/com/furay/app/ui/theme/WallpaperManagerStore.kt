package com.furay.app.ui.theme

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.furay.app.data.log.AppLog
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.FaMediaClient
import com.furay.app.data.repository.FurRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Snapshot of the device system wallpaper state retrieved safely across Android 8–16+.
 */
internal data class SystemWallpaperLoadResult(
    val bitmap: Bitmap?,
    val paletteColorsArgb: List<Long>,
    val permissionRestricted: Boolean
)

/**
 * Handles persisting, decoding, and color-sampling custom, favorite, and system wallpapers.
 */
object WallpaperManagerStore {

    private const val TAG = "WallpaperStore"
    private const val WALLPAPER_DIR = "wallpapers"
    private const val CUSTOM_FILE_NAME = "custom_wallpaper.img"
    private const val FAVORITE_FILE_NAME = "favorite_wallpaper.img"
    private const val MAX_WALLPAPER_BYTES = 25 * 1024 * 1024L
    private const val BUFFER_SIZE = 16 * 1024
    private const val SEED_SAMPLE_DIM = 48

    fun fileForMode(context: Context, mode: WallpaperMode): File? {
        val dir = File(context.applicationContext.filesDir, WALLPAPER_DIR)
        return when (mode) {
            WallpaperMode.CUSTOM_IMAGE -> File(dir, CUSTOM_FILE_NAME)
            WallpaperMode.FAVORITE_IMAGE -> File(dir, FAVORITE_FILE_NAME)
            else -> null
        }
    }

    /** Copies and validates a user-picked image URI into private app storage. */
    suspend fun importFromUri(context: Context, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val target = fileForMode(appContext, WallpaperMode.CUSTOM_IMAGE)
                ?: error("Unsupported wallpaper target")
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open image stream")
            input.use { stream ->
                writeValidatedImageAtomically(stream, target)
            }
            target
        }.onFailure { err ->
            AppLog.warning(TAG, "Custom wallpaper import failed: ${err.javaClass.simpleName}")
        }
    }

    /** Downloads the best available image for a favorited [Submission] into private storage. */
    suspend fun importFromFavorite(
        context: Context,
        repository: FurRepository,
        submission: Submission
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val resolvedUrl = resolveFavoriteImageUrl(repository, submission)
            if (resolvedUrl.isBlank()) {
                throw IOException("Submission has no downloadable image URL")
            }
            val target = fileForMode(appContext, WallpaperMode.FAVORITE_IMAGE)
                ?: error("Unsupported wallpaper target")
            val response = FaMediaClient.newCall(resolvedUrl).execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}")
                }
                val body = resp.body
                body.byteStream().use { stream ->
                    writeValidatedImageAtomically(stream, target)
                }
            }
            target
        }.onFailure { err ->
            AppLog.warning(TAG, "Favorite wallpaper import failed: ${err.javaClass.simpleName}")
        }
    }

    private suspend fun resolveFavoriteImageUrl(
        repository: FurRepository,
        submission: Submission
    ): String {
        if (submission.fullImageUrl.isNotBlank()) return normalizeImageUrl(submission.fullImageUrl)
        val detail = runCatching {
            repository.getSubmission(submission.id, loadStoryText = false)
        }.getOrNull()
        val candidate = detail?.fullImageUrl?.takeIf { it.isNotBlank() }
            ?: detail?.fileUrl?.takeIf { isLikelyImageUrl(it) }
            ?: submission.thumbnailUrl
        return normalizeImageUrl(candidate)
    }

    private fun normalizeImageUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
    }

    private fun isLikelyImageUrl(url: String): Boolean {
        val lower = url.substringBefore('?').lowercase(java.util.Locale.ROOT)
        return lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".webp") ||
            lower.endsWith(".gif") ||
            lower.endsWith(".bmp") ||
            lower.endsWith(".avif")
    }

    private fun writeValidatedImageAtomically(input: InputStream, target: File) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val temp = File(parent, "${target.name}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_WALLPAPER_BYTES) {
                        throw IOException("Wallpaper image exceeds size limit")
                    }
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("File is not a supported bitmap image")
            }
            if (target.exists() && !target.delete()) {
                AppLog.debug(TAG, "Replacing existing wallpaper file in place")
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (err: Exception) {
            temp.delete()
            throw err
        }
    }

    /** Decodes a persisted wallpaper file downsampled to at most [maxDimPx] along its longer edge. */
    suspend fun loadDownsampledBitmap(file: File, maxDimPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) return@withContext null
        try {
            val safeMax = maxDimPx.coerceIn(720, 2560)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return@withContext null

            var sample = 1
            while (max(srcW / sample, srcH / sample) > safeMax * 1.4f) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@withContext null
            applyExifOrientation(file, decoded)
        } catch (err: OutOfMemoryError) {
            AppLog.warning(TAG, "Wallpaper decode OOM: ${err.javaClass.simpleName}")
            null
        } catch (err: Exception) {
            AppLog.warning(TAG, "Wallpaper decode failed: ${err.javaClass.simpleName}")
            null
        }
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    /**
     * Returns true when system wallpaper rendering should go directly through
     * `FLAG_SHOW_WALLPAPER` window passthrough instead of calling `WallpaperManager.getDrawable()`:
     * - Live wallpapers (`wallpaperInfo != null`): AOSP returns the built-in default static
     *   wallpaper instead of the live wallpaper surface.
     * - Android 13+ (API 33+): `getDrawable()` requires `MANAGE_EXTERNAL_STORAGE` and otherwise
     *   returns the built-in default wallpaper (Android 13) or throws `SecurityException` (14+).
     */
    internal fun shouldUseWindowWallpaperDirectly(
        sdkInt: Int,
        hasLiveWallpaper: Boolean
    ): Boolean = hasLiveWallpaper || sdkInt >= Build.VERSION_CODES.TIRAMISU

    /**
     * Attempts to load the device system wallpaper drawable (downsampled) and extracts
     * system wallpaper palette colors on API 27+. On Android 13+ or when a live wallpaper is
     * active, returns `bitmap = null` directly so callers render the real system wallpaper via
     * `FLAG_SHOW_WALLPAPER` window passthrough.
     */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    internal suspend fun loadSystemWallpaper(
        context: Context,
        maxDimPx: Int
    ): SystemWallpaperLoadResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val palette = readSystemWallpaperPalette(appContext)
        val manager = runCatching { WallpaperManager.getInstance(appContext) }.getOrNull()
            ?: return@withContext SystemWallpaperLoadResult(null, palette, permissionRestricted = true)

        val hasLiveWallpaper = runCatching { manager.wallpaperInfo != null }.getOrDefault(false)
        if (shouldUseWindowWallpaperDirectly(Build.VERSION.SDK_INT, hasLiveWallpaper)) {
            return@withContext SystemWallpaperLoadResult(
                bitmap = null,
                paletteColorsArgb = palette,
                permissionRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            )
        }

        var restricted = false
        val drawable = try {
            manager.drawable
        } catch (_: SecurityException) {
            restricted = true
            null
        } catch (err: Exception) {
            AppLog.debug(TAG, "System wallpaper drawable unavailable: ${err.javaClass.simpleName}")
            null
        }

        if (drawable == null) {
            return@withContext SystemWallpaperLoadResult(null, palette, permissionRestricted = restricted)
        }

        val bitmap = runCatching {
            val safeMax = maxDimPx.coerceIn(720, 2048)
            if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                scaleDownBitmap(drawable.bitmap, safeMax)
            } else {
                val rawW = drawable.intrinsicWidth.takeIf { it > 0 } ?: 1080
                val rawH = drawable.intrinsicHeight.takeIf { it > 0 } ?: 1920
                val scale = (safeMax.toFloat() / max(rawW, rawH).toFloat()).coerceAtMost(1f)
                val outW = (rawW * scale).roundToInt().coerceAtLeast(1)
                val outH = (rawH * scale).roundToInt().coerceAtLeast(1)
                val canvasBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(canvasBitmap)
                drawable.setBounds(0, 0, outW, outH)
                drawable.draw(canvas)
                canvasBitmap
            }
        }.onFailure { err ->
            AppLog.warning(TAG, "System wallpaper rasterize failed: ${err.javaClass.simpleName}")
        }.getOrNull()

        SystemWallpaperLoadResult(bitmap, palette, permissionRestricted = false)
    }

    private fun scaleDownBitmap(source: Bitmap, maxDimPx: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxDimPx) {
            return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        }
        val ratio = maxDimPx.toFloat() / longest.toFloat()
        val targetW = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (source.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    /** Returns up to 3 representative colors from `WallpaperManager.getWallpaperColors` (API 27+). */
    fun readSystemWallpaperPalette(context: Context): List<Long> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return emptyList()
        return runCatching {
            val colors = WallpaperManager.getInstance(context.applicationContext)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return@runCatching emptyList()
            buildList {
                add(ThemeConfig.forceOpaqueArgb(colors.primaryColor.toArgb().toLong()))
                colors.secondaryColor?.let { add(ThemeConfig.forceOpaqueArgb(it.toArgb().toLong())) }
                colors.tertiaryColor?.let { add(ThemeConfig.forceOpaqueArgb(it.toArgb().toLong())) }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    /**
     * Reads the device's dynamic Monet seed color:
     * - API 31+: `android.R.color.system_accent1_500`
     * - API 27–30: `WallpaperManager.getWallpaperColors(FLAG_SYSTEM).primaryColor`
     * - Fallback: [ThemeConfig.DEFAULT_CUSTOM_ACCENT_ARGB]
     */
    fun readSystemSeedArgb(context: Context): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val accent = runCatching {
                ContextCompat.getColor(context, android.R.color.system_accent1_500)
            }.getOrNull()
            if (accent != null) {
                return ThemeConfig.forceOpaqueArgb(accent.toLong())
            }
        }
        return readSystemWallpaperPalette(context).firstOrNull()
            ?: ThemeConfig.DEFAULT_CUSTOM_ACCENT_ARGB
    }

    /** Extracts a vibrant Monet seed ARGB color from [bitmap] on a downscaled copy. */
    suspend fun extractSeedFromBitmap(bitmap: Bitmap): Long? = withContext(Dispatchers.Default) {
        runCatching {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val scale = (SEED_SAMPLE_DIM.toFloat() / max(w, h).toFloat()).coerceAtMost(1f)
            val sw = (w * scale).roundToInt().coerceAtLeast(1)
            val sh = (h * scale).roundToInt().coerceAtLeast(1)
            val tiny = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
            val pixels = IntArray(sw * sh)
            tiny.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            if (tiny !== bitmap) tiny.recycle()
            MonetColorEngine.extractSeedFromPixels(pixels)
        }.getOrNull()
    }
}
