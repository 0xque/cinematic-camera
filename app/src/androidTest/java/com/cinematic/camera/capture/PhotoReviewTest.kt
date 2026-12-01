package com.cinematic.camera.capture

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.cinematic.camera.media.PhotoReview
import com.cinematic.camera.media.PhotoReviewState
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class PhotoReviewTest {
    @Test fun readsOnlyTheExactJpegAndClearsItsRecipeOnFailedRecapture() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "photo_review_test_${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefsName, mode)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val fixtures = mutableListOf<Uri>()
        fun insert(bytes: ByteArray): Pair<Uri, String> {
            val title = "CAMX_AUTO_LOOK_TEST_${UUID.randomUUID()}.jpg"
            val resolver = context.contentResolver
            val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, title)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Cinematic Camera Tests")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }))
            fixtures += uri
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1)
            return uri to title
        }
        try {
            val brightBytes = jpeg(230)
            val darkBytes = jpeg(36)
            val (brightUri, brightTitle) = insert(brightBytes)
            val (darkUri, darkTitle) = insert(darkBytes)
            val (invalidUri, invalidTitle) = insert(byteArrayOf(1, 2, 3))
            val review = PhotoReview(isolated, scope)

            withContext(Dispatchers.Main) { review.clear(); review.saved(brightUri, brightTitle) }
            assertEquals("Soft Portrait", ready(review, brightUri).graded?.recipe?.lookName)
            withContext(Dispatchers.Main) { review.clear(); review.saved(darkUri, darkTitle) }
            val dark = ready(review, darkUri)
            val graded = checkNotNull(dark.graded)
            assertEquals("Moonlit", graded.recipe.lookName)
            assertFalse(dark.original.sameAs(graded.bitmap))
            assertArrayEquals(brightBytes, read(context, brightUri))
            assertArrayEquals(darkBytes, read(context, darkUri))

            withContext(Dispatchers.Main) { review.close() }
            val reopened = PhotoReview(isolated, scope)
            assertEquals(graded.recipe, ready(reopened, darkUri).graded?.recipe)

            withContext(Dispatchers.Main) {
                reopened.clear()
                assertSame(PhotoReviewState.Empty, reopened.state.value)
                reopened.saved(invalidUri, invalidTitle)
            }
            withTimeout(10_000) { reopened.state.first { it == PhotoReviewState.Unavailable } }
            assertArrayEquals(darkBytes, read(context, darkUri))
        } finally {
            scope.cancel()
            fixtures.forEach { context.contentResolver.delete(it, null, null) }
            context.deleteSharedPreferences(prefsName)
        }
    }

    private suspend fun ready(review: PhotoReview, uri: Uri) = withTimeout(10_000) {
        review.state.first { it is PhotoReviewState.Ready && it.uri == uri } as PhotoReviewState.Ready
    }

    private fun read(context: Context, uri: Uri) =
        checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }

    private fun jpeg(gray: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.rgb(gray, gray, gray))
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
