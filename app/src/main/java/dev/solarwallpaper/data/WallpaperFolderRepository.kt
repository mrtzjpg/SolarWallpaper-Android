package dev.solarwallpaper.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import dev.solarwallpaper.util.NaturalOrderComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WallpaperFrame(
    val uri: Uri,
    val name: String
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
                        WallpaperFrame(
                            uri = file.uri,
                            name = file.name ?: file.uri.lastPathSegment ?: "Bild"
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
     * Lädt ein Bild speicherschonend mittels inSampleSize passend zur Zielauflösung
     * und berücksichtigt ggf. die EXIF-Drehung.
     */
    fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        val safeW = reqWidth.coerceAtLeast(64)
        val safeH = reqHeight.coerceAtLeast(64)

        return try {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
                return null
            }

            val sampleSize = calculateInSampleSize(
                srcWidth = boundsOptions.outWidth,
                srcHeight = boundsOptions.outHeight,
                reqWidth = safeW,
                reqHeight = safeH
            )

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            applyExifRotationIfNeeded(context, uri, decoded)
        } catch (_: Exception) {
            null
        }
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
