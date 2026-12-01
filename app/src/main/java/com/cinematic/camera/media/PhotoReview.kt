package com.cinematic.camera.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.media.ExifInterface as Exif
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.cinematic.camera.color.StillLookRecipe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal sealed interface PhotoReviewState {
    data object Empty : PhotoReviewState
    data object Preparing : PhotoReviewState
    data object Unavailable : PhotoReviewState
    data class Ready(val uri: Uri, val original: Bitmap, val graded: GradedPreview?) : PhotoReviewState
}

internal data class GradedPreview(val bitmap: Bitmap, val recipe: StillLookRecipe)

/** Main-thread state for the latest single JPEG. Only its recipe and MediaStore identity are persisted. */
internal class PhotoReview(private val app: Context, private val scope: CoroutineScope) {
    private data class Source(val uri: Uri, val title: String)
    private data class Saved(val source: Source, val recipe: StillLookRecipe)

    private val preferences = app.getSharedPreferences("photo_auto_look", Context.MODE_PRIVATE)
    private val review = MutableStateFlow<PhotoReviewState>(PhotoReviewState.Empty)
    val state = review.asStateFlow()
    private var work: Job? = scope.launch {
        try {
            val restored = withContext(worker) {
                val json = preferences.getString("latest", null)?.let(::JSONObject) ?: return@withContext null
                val source = Source(Uri.parse(json.getString("uri")), json.getString("title"))
                require(json.getInt("version") == 1 && source.uri.scheme == "content" &&
                    source.uri.authority == MediaStore.AUTHORITY)
                val samePhoto = app.contentResolver.query(source.uri, arrayOf(MediaStore.Images.Media.DISPLAY_NAME),
                    null, null, null)?.use { it.moveToFirst() && it.getString(0) == source.title } == true
                require(samePhoto) { "Saved photo is no longer available." }
                prepare(source, StillLookRecipe(json.getString("look"), json.getDouble("strength").toFloat(),
                    json.getDouble("exposureEv").toFloat()))
            }
            if (restored != null) review.value = restored
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.d("CinematicCamera", "Could not restore photo Auto Look", error)
            persist(null)
        }
    }

    fun clear() {
        work?.cancel()
        review.value = PhotoReviewState.Empty
        persist(null)
    }

    fun saved(uri: Uri, title: String) {
        work?.cancel()
        val source = Source(uri, title)
        review.value = PhotoReviewState.Preparing
        work = scope.launch {
            try {
                val preview = withContext(worker) { prepare(source) }
                preview.graded?.let { persist(Saved(source, it.recipe)) }
                review.value = preview
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.w("CinematicCamera", "Photo Auto Look preview unavailable", error)
                review.value = PhotoReviewState.Unavailable
            }
        }
    }

    fun close() { work?.cancel() }

    private fun persist(saved: Saved?) {
        scope.launch(worker) {
            val value = saved?.let { (source, recipe) ->
                JSONObject().put("version", 1).put("uri", source.uri.toString()).put("title", source.title)
                    .put("look", recipe.lookName).put("strength", recipe.strength.toDouble())
                    .put("exposureEv", recipe.exposureEv.toDouble()).toString()
            }
            preferences.edit().putString("latest", value).apply()
        }
    }

    private fun prepare(source: Source, storedRecipe: StillLookRecipe? = null): PhotoReviewState.Ready {
        val original = decodeThumbnail(source.uri)
        val width = original.width
        val height = original.height
        val pixels = IntArray(width * height)
        original.getPixels(pixels, 0, width, 0, 0, width, height)
        val recipe = storedRecipe ?: StillLookRecipe.fromSample(sceneSample(pixels, width, height))
        val graded = recipe?.let {
            GradedPreview(Bitmap.createBitmap(it.render(pixels), width, height, Bitmap.Config.ARGB_8888), it)
        }
        return PhotoReviewState.Ready(source.uri, original, graded)
    }

    private fun decodeThumbnail(uri: Uri): Bitmap {
        val resolver = app.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outMimeType == "image/jpeg" && bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid JPEG." }
        var sample = 1
        val longestEdge = maxOf(bounds.outWidth, bounds.outHeight).toLong()
        while ((longestEdge + sample - 1) / sample > 640) sample *= 2
        val orientation = resolver.openInputStream(uri)?.use {
            Exif(it).getAttributeInt(Exif.TAG_ORIENTATION, Exif.ORIENTATION_NORMAL)
        } ?: Exif.ORIENTATION_NORMAL
        val decoded = checkNotNull(resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            })
        }) { "Could not decode JPEG." }
        val transform = Matrix()
        when (orientation) {
            Exif.ORIENTATION_FLIP_HORIZONTAL, Exif.ORIENTATION_FLIP_VERTICAL,
            Exif.ORIENTATION_TRANSPOSE, Exif.ORIENTATION_TRANSVERSE -> transform.setScale(-1f, 1f)
        }
        transform.postRotate(when (orientation) {
            Exif.ORIENTATION_ROTATE_180, Exif.ORIENTATION_FLIP_VERTICAL -> 180f
            Exif.ORIENTATION_ROTATE_270, Exif.ORIENTATION_TRANSPOSE -> 270f
            Exif.ORIENTATION_ROTATE_90, Exif.ORIENTATION_TRANSVERSE -> 90f
            else -> 0f
        })
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, false)
        if (oriented !== decoded) decoded.recycle()
        return oriented
    }

    private fun sceneSample(pixels: IntArray, width: Int, height: Int): ByteArray {
        val rgba = ByteArray(64 * 36 * 4)
        for (y in 0 until 36) for (x in 0 until 64) {
            val rgb = pixels[((2 * y + 1) * height / 72) * width + (2 * x + 1) * width / 128]
            val i = (y * 64 + x) * 4
            rgba[i] = (rgb shr 16).toByte()
            rgba[i + 1] = (rgb shr 8).toByte()
            rgba[i + 2] = rgb.toByte()
            rgba[i + 3] = 0xff.toByte()
        }
        return rgba
    }

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val worker = Dispatchers.IO.limitedParallelism(1)
    }
}
