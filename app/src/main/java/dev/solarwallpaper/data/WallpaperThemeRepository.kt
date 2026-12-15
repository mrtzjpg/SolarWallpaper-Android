package dev.solarwallpaper.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import dev.solarwallpaper.util.NaturalOrderComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Manages up to 5 locally cached themes (imported from either a folder or a .ddw / .zip archive).
 * Every imported frame is converted once into fast display WebP (~500-800 KB) and preview WebP (~35 KB)
 * so switching between saved themes is instant and 40+ MB originals never cause OOM crashes.
 */
object WallpaperThemeRepository {

    suspend fun importFromFolder(
        context: Context,
        treeUri: Uri,
        onProgress: (done: Int, total: Int) -> Unit
    ): SavedTheme? = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext null
        if (!root.canRead()) return@withContext null

        val sourceFiles = root.listFiles()
            .asSequence()
            .filter { it.isFile }
            .filter { file ->
                val mime = file.type?.lowercase().orEmpty()
                val name = file.name.orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase()
                (mime.startsWith("image/") && !mime.contains("gif") && !mime.contains("svg")) ||
                    ext in DdwThemeParser.supportedImageExtensions
            }
            .sortedWith { a, b -> NaturalOrderComparator.compare(a.name.orEmpty(), b.name.orEmpty()) }
            .toList()

        if (sourceFiles.isEmpty()) return@withContext null

        val themeId = UUID.randomUUID().toString().replace("-", "").take(12)
        val themeDir = getThemeDir(context, themeId)
        val displayDir = File(themeDir, "display").apply { mkdirs() }
        val previewDir = File(themeDir, "preview").apply { mkdirs() }

        val screenMaxEdge = getScreenMaxEdge(context)
        val importedNames = mutableListOf<String>()
        var totalBytes = 0L
        val total = sourceFiles.size
        onProgress(0, total)

        try {
            sourceFiles.forEachIndexed { idx, docFile ->
                currentCoroutineContext().ensureActive()
                val targetIndex = importedNames.size
                val displayFile = frameFile(displayDir, targetIndex)
                val previewFile = frameFile(previewDir, targetIndex)

                val ok = convertUriToCacheFiles(
                    context = context,
                    uri = docFile.uri,
                    displayFile = displayFile,
                    previewFile = previewFile,
                    screenMaxEdge = screenMaxEdge
                )
                if (ok) {
                    importedNames.add(docFile.name ?: "Frame ${targetIndex + 1}")
                    totalBytes += displayFile.length() + previewFile.length()
                }
                onProgress(idx + 1, total)
            }

            if (importedNames.isEmpty()) {
                themeDir.deleteRecursively()
                return@withContext null
            }

            val folderName = root.name
                ?: treeUri.lastPathSegment?.substringAfterLast(':')
                ?: "Folder Theme"

            SavedTheme(
                id = themeId,
                name = folderName,
                credits = "",
                sourceType = ThemeSourceType.FOLDER,
                frameNames = importedNames,
                cacheSizeBytes = totalBytes,
                ddwPhases = null,
                createdAtMs = System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            themeDir.deleteRecursively()
            throw t
        }
    }

    /**
     * Streams a WinDynamicDesktop .ddw or plain .zip archive without loading all images into RAM.
     */
    suspend fun importFromArchive(
        context: Context,
        archiveUri: Uri,
        onProgress: (done: Int, total: Int) -> Unit
    ): SavedTheme? = withContext(Dispatchers.IO) {
        val rawFileName = queryDisplayName(context, archiveUri)
            ?.substringBeforeLast('.')
            ?.ifBlank { "DDW Theme" }
            ?: "DDW Theme"

        // Pass 1: inspect archive entries & read theme.json (if present)
        val allEntries = mutableListOf<String>()
        var themeJsonText: String? = null

        context.contentResolver.openInputStream(archiveUri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    val name = entry.name
                    if (!entry.isDirectory && !name.contains("..")) {
                        allEntries.add(name)
                        if (name.substringAfterLast('/').equals("theme.json", ignoreCase = true) &&
                            !name.contains("__MACOSX/")
                        ) {
                            themeJsonText = zis.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: return@withContext null

        val parsed = DdwThemeParser.parseArchiveEntries(
            entryPaths = allEntries,
            themeJsonText = themeJsonText,
            fallbackName = rawFileName
        ) ?: return@withContext null

        val themeId = UUID.randomUUID().toString().replace("-", "").take(12)
        val themeDir = getThemeDir(context, themeId)
        val displayDir = File(themeDir, "display").apply { mkdirs() }
        val previewDir = File(themeDir, "preview").apply { mkdirs() }

        val neededEntries = parsed.orderedEntryPaths.toSet()
        // Map each unique entry path to all indices where it appears in orderedEntryPaths
        val indicesByEntry = mutableMapOf<String, MutableList<Int>>()
        parsed.orderedEntryPaths.forEachIndexed { idx, path ->
            indicesByEntry.getOrPut(path) { mutableListOf() }.add(idx)
        }

        val screenMaxEdge = getScreenMaxEdge(context)
        val total = neededEntries.size
        var processed = 0
        onProgress(0, total)

        val tempDir = File(context.cacheDir, "ddw_import_$themeId").apply { mkdirs() }

        try {
            // Pass 2: stream each needed image entry to a temporary file, convert to WebP, delete temp immediately
            context.contentResolver.openInputStream(archiveUri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        val entryName = entry.name
                        val targetIndices = indicesByEntry[entryName]
                        if (!entry.isDirectory && targetIndices != null) {
                            val ext = entryName.substringAfterLast('.', "img")
                            val tempFile = File(tempDir, "frame_${processed}.$ext")
                            try {
                                FileOutputStream(tempFile).use { fos ->
                                    zis.copyTo(fos, bufferSize = 32 * 1024)
                                    fos.flush()
                                }
                                val primaryIdx = targetIndices.first()
                                val primaryDisplay = frameFile(displayDir, primaryIdx)
                                val primaryPreview = frameFile(previewDir, primaryIdx)

                                val ok = convertFileToCacheFiles(
                                    sourceFile = tempFile,
                                    displayFile = primaryDisplay,
                                    previewFile = primaryPreview,
                                    screenMaxEdge = screenMaxEdge
                                )
                                // If theme.json reused the same image index in multiple slots, copy the tiny WebPs
                                if (ok && targetIndices.size > 1) {
                                    for (extraIdx in targetIndices.drop(1)) {
                                        primaryDisplay.copyTo(frameFile(displayDir, extraIdx), overwrite = true)
                                        primaryPreview.copyTo(frameFile(previewDir, extraIdx), overwrite = true)
                                    }
                                }
                            } finally {
                                tempFile.delete()
                            }
                            processed++
                            onProgress(processed, total)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            // Compact out any frame that failed to decode and ensure contiguous 0..N-1 numbering
            val validIndices = parsed.orderedEntryPaths.indices.filter { idx ->
                val f = frameFile(displayDir, idx)
                f.exists() && f.length() > 0L
            }

            if (validIndices.isEmpty()) {
                themeDir.deleteRecursively()
                return@withContext null
            }

            val allDecoded = validIndices.size == parsed.orderedEntryPaths.size
            val finalNames = mutableListOf<String>()
            var totalBytes = 0L

            validIndices.forEachIndexed { newIdx, oldIdx ->
                val srcDisplay = frameFile(displayDir, oldIdx)
                val srcPreview = frameFile(previewDir, oldIdx)
                val dstDisplay = frameFile(displayDir, newIdx)
                val dstPreview = frameFile(previewDir, newIdx)
                if (newIdx != oldIdx) {
                    srcDisplay.renameTo(dstDisplay)
                    if (srcPreview.exists()) srcPreview.renameTo(dstPreview)
                }
                totalBytes += dstDisplay.length() + if (dstPreview.exists()) dstPreview.length() else 0L
                finalNames.add(parsed.orderedEntryPaths[oldIdx].substringAfterLast('/'))
            }

            SavedTheme(
                id = themeId,
                name = parsed.displayName,
                credits = parsed.credits,
                sourceType = ThemeSourceType.DDW_ARCHIVE,
                frameNames = finalNames,
                cacheSizeBytes = totalBytes,
                ddwPhases = if (allDecoded) parsed.ddwPhases else null,
                createdAtMs = System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            themeDir.deleteRecursively()
            throw t
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun loadDisplayBitmap(context: Context, themeId: String, frameIndex: Int): Bitmap? {
        val file = frameFile(File(getThemeDir(context, themeId), "display"), frameIndex)
        if (!file.exists() || file.length() == 0L) return null
        return decodeLocalFile(file)
    }

    fun loadPreviewBitmap(context: Context, themeId: String, frameIndex: Int): Bitmap? {
        val themeDir = getThemeDir(context, themeId)
        val preview = frameFile(File(themeDir, "preview"), frameIndex)
        if (preview.exists() && preview.length() > 0L) {
            decodeLocalFile(preview)?.let { return it }
        }
        val display = frameFile(File(themeDir, "display"), frameIndex)
        if (display.exists() && display.length() > 0L) {
            return decodeLocalFile(display)
        }
        return null
    }

    suspend fun deleteThemeCache(context: Context, themeId: String) = withContext(Dispatchers.IO) {
        getThemeDir(context, themeId).deleteRecursively()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.getDefault(), "%.1f MB", mb)
        } else {
            "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }

    private fun convertUriToCacheFiles(
        context: Context,
        uri: Uri,
        displayFile: File,
        previewFile: File,
        screenMaxEdge: Int
    ): Boolean {
        val displayBmp = decodeOriginalUriScaled(
            context = context,
            uri = uri,
            targetCalculator = { w, h -> ImageDimensionCalculator.computeDisplayTarget(w, h, screenMaxEdge) }
        ) ?: return false

        return writeDisplayAndPreview(displayBmp, displayFile, previewFile)
    }

    private fun convertFileToCacheFiles(
        sourceFile: File,
        displayFile: File,
        previewFile: File,
        screenMaxEdge: Int
    ): Boolean {
        val displayBmp = decodeOriginalFileScaled(
            file = sourceFile,
            targetCalculator = { w, h -> ImageDimensionCalculator.computeDisplayTarget(w, h, screenMaxEdge) }
        ) ?: return false

        return writeDisplayAndPreview(displayBmp, displayFile, previewFile)
    }

    private fun writeDisplayAndPreview(
        displayBmp: Bitmap,
        displayFile: File,
        previewFile: File
    ): Boolean {
        return try {
            val okDisplay = writeWebPAtomically(displayBmp, displayFile, quality = 90)
            val pTarget = ImageDimensionCalculator.computePreviewTarget(displayBmp.width, displayBmp.height)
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
            okDisplay
        } finally {
            if (!displayBmp.isRecycled) {
                displayBmp.recycle()
            }
        }
    }

    private fun decodeOriginalUriScaled(
        context: Context,
        uri: Uri,
        targetCalculator: (Int, Int) -> TargetDimensions
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                return decodeImageDecoderSource(source, targetCalculator, lowRamFallback = false)
            } catch (_: OutOfMemoryError) {
                System.gc()
                try {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    return decodeImageDecoderSource(
                        source,
                        { w, h ->
                            val b = targetCalculator(w, h)
                            TargetDimensions((b.width * 0.7f).toInt().coerceAtLeast(320), (b.height * 0.7f).toInt().coerceAtLeast(320))
                        },
                        lowRamFallback = true
                    )
                } catch (_: Throwable) {
                    return null
                }
            } catch (_: Exception) {
                // Fallback below
            }
        }
        return decodeUriWithBitmapFactory(context, uri, targetCalculator)
    }

    private fun decodeOriginalFileScaled(
        file: File,
        targetCalculator: (Int, Int) -> TargetDimensions
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(file)
                return decodeImageDecoderSource(source, targetCalculator, lowRamFallback = false)
            } catch (_: OutOfMemoryError) {
                System.gc()
                try {
                    val source = ImageDecoder.createSource(file)
                    return decodeImageDecoderSource(
                        source,
                        { w, h ->
                            val b = targetCalculator(w, h)
                            TargetDimensions((b.width * 0.7f).toInt().coerceAtLeast(320), (b.height * 0.7f).toInt().coerceAtLeast(320))
                        },
                        lowRamFallback = true
                    )
                } catch (_: Throwable) {
                    return null
                }
            } catch (_: Exception) {
                // Fallback below
            }
        }
        return decodeFileWithBitmapFactory(file, targetCalculator)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeImageDecoderSource(
        source: ImageDecoder.Source,
        targetCalculator: (Int, Int) -> TargetDimensions,
        lowRamFallback: Boolean
    ): Bitmap {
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

    private fun decodeUriWithBitmapFactory(
        context: Context,
        uri: Uri,
        targetCalculator: (Int, Int) -> TargetDimensions
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val target = targetCalculator(bounds.outWidth, bounds.outHeight)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, target.width, target.height)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val orientation = try {
                context.contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            finishBitmapFactoryScaling(decoded, orientation, targetCalculator)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeFileWithBitmapFactory(
        file: File,
        targetCalculator: (Int, Int) -> TargetDimensions
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val target = targetCalculator(bounds.outWidth, bounds.outHeight)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, target.width, target.height)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val orientation = try {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            finishBitmapFactoryScaling(decoded, orientation, targetCalculator)
        } catch (_: Throwable) {
            null
        }
    }

    private fun finishBitmapFactoryScaling(
        decoded: Bitmap,
        exifOrientation: Int,
        targetCalculator: (Int, Int) -> TargetDimensions
    ): Bitmap {
        val degrees = when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val rotated = if (degrees != 0f) {
            val m = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val finalTarget = targetCalculator(rotated.width, rotated.height)
        return if (rotated.width > finalTarget.width + 8 || rotated.height > finalTarget.height + 8) {
            Bitmap.createScaledBitmap(rotated, finalTarget.width, finalTarget.height, true).also {
                if (it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }
    }

    private fun decodeLocalFile(file: File): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeWebPAtomically(bitmap: Bitmap, targetFile: File, quality: Int): Boolean {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return try {
            FileOutputStream(tempFile).use { fos ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, fos)
                } else {
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, quality, fos)
                }
                fos.flush()
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile.exists() && targetFile.length() > 0L
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun getThemeDir(context: Context, themeId: String): File {
        return File(File(context.filesDir, "themes"), themeId)
    }

    private fun frameFile(dir: File, index: Int): File {
        return File(dir, "%03d.webp".format(index))
    }

    private fun getScreenMaxEdge(context: Context): Int {
        val dm = context.resources.displayMetrics
        return maxOf(dm.widthPixels, dm.heightPixels).coerceIn(1920, 2880)
    }

    private fun calculateInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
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
}
