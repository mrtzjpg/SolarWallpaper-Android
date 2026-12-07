package dev.solarwallpaper.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import dev.solarwallpaper.util.NaturalOrderComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class WallpaperFrame(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val cacheKey: String = ""
)

data class CacheStats(
    val cachedCount: Int,
    val totalCount: Int,
    val totalBytes: Long
)

object WallpaperFolderRepository {

    private val supportedExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp")

    suspend fun listFramesFromTree(context: Context, treeUriString: String?): List<WallpaperFrame> =
        withContext(Dispatchers.IO) {
            if (treeUriString.isNullOrBlank()) return@withContext emptyList()
            try {
                val treeUri = Uri.parse(treeUriString)
                val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
                if (!root.canRead()) return@withContext emptyList()

                root.listFiles()
                    .asSequence()
                    .filter { it.isFile }
                    .filter { file ->
                        val mime = file.type?.lowercase().orEmpty()
                        val ext = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
                        (mime.startsWith("image/") && !mime.contains("gif") && !mime.contains("svg")) ||
                            ext in supportedExtensions
                    }
                    .map { file ->
                        val name = file.name ?: file.uri.lastPathSegment ?: "Bild"
                        val size = try { file.length() } catch (_: Exception) { 0L }
                        val modified = try { file.lastModified() } catch (_: Exception) { 0L }
                        WallpaperFrame(
                            uri = file.uri,
                            name = name,
                            sizeBytes = size,
                            lastModified = modified,
                            cacheKey = sha256Short("${file.uri}|$size|$modified")
                        )
                    }
                    .sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
                    .toList()
            } catch (_: Exception) {
                emptyList()
            }
        }

    fun getFolderDisplayName(context: Context, treeUri: Uri): String {
        return try {
            DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: treeUri.lastPathSegment?.substringAfterLast(':')
                ?: "Ausgewählter Ordner"
        } catch (_: Exception) {
            "Ausgewählter Ordner"
        }
    }

    /**
     * Erzeugt einmalig für alle Bilder im Ordner schnelle WebP-Versionen im App-Speicher
     * (Display-Version ~500 KB + Mini-Vorschau ~35 KB). Bereits optimierte Dateien werden übersprungen.
     */
    suspend fun optimizeFolderToCache(
        context: Context,
        folderUri: String,
        frames: List<WallpaperFrame>,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): CacheStats = withContext(Dispatchers.IO) {
        val folderDir = getFolderCacheDir(context, folderUri)
        val displayDir = File(folderDir, "display").apply { mkdirs() }
        val previewDir = File(folderDir, "preview").apply { mkdirs() }

        // Nicht mehr im Ordner vorhandene alte Cache-Dateien aufräumen
        val validFiles = frames.map { "${it.cacheKey}.webp" }.toSet()
        displayDir.listFiles()?.forEach { f ->
            if (f.name !in validFiles) f.delete()
        }
        previewDir.listFiles()?.forEach { f ->
            if (f.name !in validFiles) f.delete()
        }

        // Cache-Ordner alter, nicht mehr gewählter Ordner entfernen
        cleanupOtherFolderCaches(context, keepFolderHash = folderDir.name)

        val screenMaxEdge = getScreenMaxEdge(context)
        val total = frames.size
        var completed = 0
        onProgress(0, total)

        for (frame in frames) {
            currentCoroutineContext().ensureActive()
            val displayFile = File(displayDir, "${frame.cacheKey}.webp")
            val previewFile = File(previewDir, "${frame.cacheKey}.webp")

            val needDisplay = !displayFile.exists() || displayFile.length() == 0L
            val needPreview = !previewFile.exists() || previewFile.length() == 0L

            if (needDisplay || needPreview) {
                buildFrameCacheFiles(
                    context = context,
                    frame = frame,
                    displayFile = displayFile,
                    previewFile = previewFile,
                    screenMaxEdge = screenMaxEdge,
                    writeDisplay = needDisplay,
                    writePreview = needPreview
                )
            }

            completed++
            onProgress(completed, total)
        }

        computeCacheStats(context, folderUri, frames)
    }

    /**
     * Lädt die optimierte Display-Version aus dem lokalen WebP-Cache (~15-30 ms).
     * Falls ein Bild noch nicht im Cache liegt, wird es on-the-fly optimiert und gespeichert.
     */
    fun loadDisplayBitmap(
        context: Context,
        folderUri: String?,
        frame: WallpaperFrame
    ): Bitmap? {
        if (!folderUri.isNullOrBlank() && frame.cacheKey.isNotBlank()) {
            val folderDir = getFolderCacheDir(context, folderUri)
            val displayFile = File(File(folderDir, "display"), "${frame.cacheKey}.webp")
            val previewFile = File(File(folderDir, "preview"), "${frame.cacheKey}.webp")

            if (displayFile.exists() && displayFile.length() > 0L) {
                decodeLocalFile(displayFile)?.let { return it }
            }

            // Noch nicht gecached -> einmalig direkt erzeugen
            val screenMaxEdge = getScreenMaxEdge(context)
            buildFrameCacheFiles(
                context = context,
                frame = frame,
                displayFile = displayFile,
                previewFile = previewFile,
                screenMaxEdge = screenMaxEdge,
                writeDisplay = true,
                writePreview = !previewFile.exists() || previewFile.length() == 0L
            )
            if (displayFile.exists() && displayFile.length() > 0L) {
                decodeLocalFile(displayFile)?.let { return it }
            }
        }

        // Direkter Fallback ohne Cache
        val screenMaxEdge = getScreenMaxEdge(context)
        return decodeOriginalScaled(
            context = context,
            uri = frame.uri,
            targetCalculator = { w, h -> ImageDimensionCalculator.computeDisplayTarget(w, h, screenMaxEdge) }
        )
    }

    /**
     * Lädt die winzige Vorschau-Version für flüssiges Ziehen am 24h-Slider.
     */
    fun loadPreviewBitmap(
        context: Context,
        folderUri: String?,
        frame: WallpaperFrame
    ): Bitmap? {
        if (!folderUri.isNullOrBlank() && frame.cacheKey.isNotBlank()) {
            val folderDir = getFolderCacheDir(context, folderUri)
            val previewFile = File(File(folderDir, "preview"), "${frame.cacheKey}.webp")
            if (previewFile.exists() && previewFile.length() > 0L) {
                decodeLocalFile(previewFile)?.let { return it }
            }

            // Falls Display-Cache schon existiert, super-schnell daraus die Preview erstellen
            val displayFile = File(File(folderDir, "display"), "${frame.cacheKey}.webp")
            if (displayFile.exists() && displayFile.length() > 0L) {
                val displayBmp = decodeLocalFile(displayFile)
                if (displayBmp != null) {
                    val previewTarget = ImageDimensionCalculator.computePreviewTarget(
                        displayBmp.width,
                        displayBmp.height
                    )
                    val scaled = Bitmap.createScaledBitmap(
                        displayBmp,
                        previewTarget.width,
                        previewTarget.height,
                        true
                    )
                    if (scaled !== displayBmp) displayBmp.recycle()
                    writeWebPAtomically(scaled, previewFile, quality = 82)
                    return scaled
                }
            }
        }

        return decodeOriginalScaled(
            context = context,
            uri = frame.uri,
            targetCalculator = { w, h -> ImageDimensionCalculator.computePreviewTarget(w, h) }
        )
    }

    fun computeCacheStats(
        context: Context,
        folderUri: String?,
        frames: List<WallpaperFrame>
    ): CacheStats {
        if (folderUri.isNullOrBlank() || frames.isEmpty()) {
            return CacheStats(cachedCount = 0, totalCount = frames.size, totalBytes = 0L)
        }
        val folderDir = getFolderCacheDir(context, folderUri)
        val displayDir = File(folderDir, "display")
        val previewDir = File(folderDir, "preview")

        var cached = 0
        var bytes = 0L
        for (frame in frames) {
            val dFile = File(displayDir, "${frame.cacheKey}.webp")
            val pFile = File(previewDir, "${frame.cacheKey}.webp")
            if (dFile.exists() && dFile.length() > 0L) {
                cached++
                bytes += dFile.length()
            }
            if (pFile.exists() && pFile.length() > 0L) {
                bytes += pFile.length()
            }
        }
        return CacheStats(cachedCount = cached, totalCount = frames.size, totalBytes = bytes)
    }

    suspend fun clearAllCache(context: Context) = withContext(Dispatchers.IO) {
        val baseDir = File(context.filesDir, "wallpaper_cache")
        if (baseDir.exists()) {
            baseDir.deleteRecursively()
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(java.util.Locale.GERMAN, "%.1f MB", mb)
        } else {
            "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }

    private fun buildFrameCacheFiles(
        context: Context,
        frame: WallpaperFrame,
        displayFile: File,
        previewFile: File,
        screenMaxEdge: Int,
        writeDisplay: Boolean,
        writePreview: Boolean
    ) {
        displayFile.parentFile?.mkdirs()
        previewFile.parentFile?.mkdirs()

        val displayBmp = if (writeDisplay) {
            decodeOriginalScaled(
                context = context,
                uri = frame.uri,
                targetCalculator = { w, h -> ImageDimensionCalculator.computeDisplayTarget(w, h, screenMaxEdge) }
            )
        } else {
            decodeLocalFile(displayFile)
        }

        if (displayBmp != null) {
            try {
                if (writeDisplay) {
                    writeWebPAtomically(displayBmp, displayFile, quality = 90)
                }
                if (writePreview) {
                    val pTarget = ImageDimensionCalculator.computePreviewTarget(
                        displayBmp.width,
                        displayBmp.height
                    )
                    val previewBmp = if (displayBmp.width > pTarget.width || displayBmp.height > pTarget.height) {
                        Bitmap.createScaledBitmap(displayBmp, pTarget.width, pTarget.height, true)
                    } else {
                        displayBmp
                    }
                    try {
                        writeWebPAtomically(previewBmp, previewFile, quality = 82)
                    } finally {
                        if (previewBmp !== displayBmp && !previewBmp.isRecycled) {
                            previewBmp.recycle()
                        }
                    }
                }
            } finally {
                if (!displayBmp.isRecycled) {
                    displayBmp.recycle()
                }
            }
        }
    }

    /**
     * Dekodiert selbst 40+ MB große PNG/JPG-Dateien speicherschonend in einem einzigen Durchlauf
     * (ab Android 9 via ImageDecoder mit direkter Zielskalierung und automatischer EXIF-Drehung).
     */
    private fun decodeOriginalScaled(
        context: Context,
        uri: Uri,
        targetCalculator: (srcW: Int, srcH: Int) -> TargetDimensions
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return decodeWithImageDecoder(context, uri, targetCalculator, lowRamFallback = false)
            } catch (_: OutOfMemoryError) {
                System.gc()
                try {
                    return decodeWithImageDecoder(
                        context = context,
                        uri = uri,
                        targetCalculator = { w, h ->
                            val base = targetCalculator(w, h)
                            TargetDimensions((base.width * 0.7f).toInt().coerceAtLeast(320), (base.height * 0.7f).toInt().coerceAtLeast(320))
                        },
                        lowRamFallback = true
                    )
                } catch (_: Throwable) {
                    return null
                }
            } catch (_: Exception) {
                // Fallback auf BitmapFactory falls ein Provider ImageDecoder nicht unterstützt
            }
        }

        return decodeWithBitmapFactory(context, uri, targetCalculator)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(
        context: Context,
        uri: Uri,
        targetCalculator: (srcW: Int, srcH: Int) -> TargetDimensions,
        lowRamFallback: Boolean
    ): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val target = targetCalculator(info.size.width, info.size.height)
            decoder.setTargetSize(target.width, target.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = if (lowRamFallback) {
                ImageDecoder.MEMORY_POLICY_LOW_RAM
            } else {
                ImageDecoder.MEMORY_POLICY_DEFAULT
            }
        }
    }

    private fun decodeWithBitmapFactory(
        context: Context,
        uri: Uri,
        targetCalculator: (srcW: Int, srcH: Int) -> TargetDimensions
    ): Bitmap? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) return null

            val target = targetCalculator(boundsOptions.outWidth, boundsOptions.outHeight)
            val sampleSize = calculateInSampleSize(
                srcWidth = boundsOptions.outWidth,
                srcHeight = boundsOptions.outHeight,
                reqWidth = target.width,
                reqHeight = target.height
            )

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            val rotated = applyExifRotationIfNeeded(context, uri, decoded)
            val finalTarget = targetCalculator(rotated.width, rotated.height)
            if (rotated.width > finalTarget.width + 8 || rotated.height > finalTarget.height + 8) {
                val scaled = Bitmap.createScaledBitmap(rotated, finalTarget.width, finalTarget.height, true)
                if (scaled !== rotated) rotated.recycle()
                scaled
            } else {
                rotated
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeLocalFile(file: File): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeWebPAtomically(bitmap: Bitmap, targetFile: File, quality: Int) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            FileOutputStream(tempFile).use { fos ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, fos)
                } else {
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, quality, fos)
                }
                fos.flush()
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (_: Exception) {
            tempFile.delete()
        }
    }

    private fun getFolderCacheDir(context: Context, folderUri: String): File {
        val baseDir = File(context.filesDir, "wallpaper_cache")
        return File(baseDir, sha256Short(folderUri))
    }

    private fun cleanupOtherFolderCaches(context: Context, keepFolderHash: String) {
        val baseDir = File(context.filesDir, "wallpaper_cache")
        baseDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name != keepFolderHash) {
                dir.deleteRecursively()
            }
        }
    }

    private fun getScreenMaxEdge(context: Context): Int {
        val dm = context.resources.displayMetrics
        return maxOf(dm.widthPixels, dm.heightPixels).coerceIn(1920, 2880)
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun applyExifRotationIfNeeded(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap

        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) {
            bitmap.recycle()
        }
        return rotated
    }
}
