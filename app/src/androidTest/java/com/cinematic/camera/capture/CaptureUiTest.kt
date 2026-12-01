package com.cinematic.camera.capture

import android.content.ContentUris
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.cinematic.camera.MainActivity
import com.cinematic.camera.media.Clips
import java.security.MessageDigest
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureUiTest {
    @Test fun switchesCaptureModeAndDisclosesProFromMainActivity() {
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        test.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.CAMERA)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            val minTouchSize = (48 * context.resources.displayMetrics.density).roundToInt()
            val compact = context.resources.configuration.smallestScreenWidthDp < 600
            val orientations = if (compact) listOf(
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE
            ) else emptyList()
            fun checkControls() {
                val photo = find("Photo", 15_000)
                val pro = find("Pro controls", 5_000)
                assertTargetSize(photo, minTouchSize)
                assertTargetSize(pro, minTouchSize)
                assertNull(findNode("Exposure", 700, clickable = true))

                assertTrue(photo.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTargetSize(find("Take photo", 20_000), minTouchSize)
                assertModeSelected(find("Photo", 4_000))
                assertTrue(find("Pro controls", 4_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(find("Exposure", 5_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertNotNull(findNode("Motion angle", 5_000, clickable = false))
                assertTrue(find("Back to Pro", 4_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                find("Exposure", 4_000)
                assertTrue(find("Close", 4_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                find("Take photo", 5_000)
                assertNull(findNode("Exposure", 700, clickable = true))

                assertTrue(find("Video", 4_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTargetSize(find("Record video", 20_000), minTouchSize)
                assertModeSelected(find("Video", 4_000))
                assertTrue(find("Pro controls", 4_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                find("Close", 4_000)
                assertTrue(test.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                find("Record video", 5_000)
                assertNull(findNode("Close", 700, clickable = true))
            }
            if (orientations.isEmpty()) {
                checkControls()
            } else {
                for ((requested, expected) in orientations) {
                    activity.onActivity { it.requestedOrientation = requested }
                    val until = SystemClock.elapsedRealtime() + 8_000
                    var actual = Configuration.ORIENTATION_UNDEFINED
                    while (actual != expected && SystemClock.elapsedRealtime() < until) {
                        activity.onActivity { actual = it.resources.configuration.orientation }
                        if (actual != expected) SystemClock.sleep(100)
                    }
                    assertEquals("Activity orientation", expected, actual)
                    checkControls()
                }
            }
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun capturesJpegAndReviewsAutoLookFromTheCamera() {
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        test.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.CAMERA)
        val before = appPhotos(context)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue(find("Photo", 15_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(find("Take photo", 20_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val until = SystemClock.elapsedRealtime() + 20_000
                var added = appPhotos(context) - before
                while (added.isEmpty() && SystemClock.elapsedRealtime() < until) {
                    SystemClock.sleep(200)
                    added = appPhotos(context) - before
                }
                val source = added.single()
                val review = find("Review last photo", 20_000)
                assertTargetSize(review, (48 * context.resources.displayMetrics.density).roundToInt())
                find("Take photo", 2_000)
                val originalHash = sha256(context, source)

                assertTrue(review.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val original = findNode("Original", 2_000, clickable = true)
                if (original != null) {
                    assertTrue(original.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertNotNull(findNode("Original photo", 3_000, clickable = false))
                    assertTrue(find("Auto Look", 3_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertNotNull(findNode("Photo with Auto Look", 3_000, clickable = false))
                    assertTrue(find("Dismiss look", 3_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    assertNull(findNode("Review last photo", 1_000, clickable = true))
                } else {
                    assertNotNull(findNode("Original photo", 3_000, clickable = false))
                    assertTrue(find("Close", 3_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                find("Take photo", 3_000)
                assertArrayEquals(originalHash, sha256(context, source))
                assertEquals(setOf(source), appPhotos(context) - before)
            }
        } finally {
            (appPhotos(context) - before).forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    @Test fun recordsWithMicrophoneAndPublishesAnInspectableMp4() {
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        val app = context.packageName
        val automation = test.uiAutomation
        automation.grantRuntimePermission(app, android.Manifest.permission.CAMERA)
        automation.grantRuntimePermission(app, android.Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT < 29) {
            automation.grantRuntimePermission(app, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val clips = Clips(context)
        val before = clips.list().map { it.uri }.toSet()
        val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(app))
        context.startActivity(launch)
        assertTrue(find("Video", 15_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val record = find("Record video", 20_000)
        assertTrue(record.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        find("Recording, stop", 15_000)
        SystemClock.sleep(2_000)
        assertTrue(find("Recording, stop", 5_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val until = SystemClock.elapsedRealtime() + 20_000
        var newClip = clips.list().firstOrNull { it.uri !in before }
        while (newClip == null && SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(200)
            newClip = clips.list().firstOrNull { it.uri !in before }
        }
        assertNotNull("A new clip manifest should be published", newClip)
        val captured = checkNotNull(newClip)
        try {
            val measured = clips.inspect(captured.uri)
            assertEquals("video/avc", measured.getString("videoMime"))
            assertTrue("Microphone audio samples are present", measured.getBoolean("audioTrack"))
            assertTrue(measured.getInt("videoSamples") > 10)
            assertTrue(measured.getInt("width") > 0 && measured.getInt("height") > 0)
            assertEquals("DIRECT", captured.details.getJSONObject("capture").getString("pipeline"))
            assertTrue(find("Review last video", 5_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertNotNull(findNode(captured.title, 5_000, clickable = false))
            find("Play", 5_000)
            assertTrue(find("Back to camera", 5_000).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            find("Record video", 15_000)
        } finally {
            clips.delete(captured)
        }
    }

    @Suppress("DEPRECATION")
    private fun assertModeSelected(node: AccessibilityNodeInfo) {
        assertTrue("${node.text} should be selected", node.isChecked || node.isSelected)
    }

    private fun assertTargetSize(node: AccessibilityNodeInfo, minimum: Int) {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        assertTrue("Touch target for ${node.text ?: node.contentDescription} is too small: $bounds",
            bounds.width() >= minimum && bounds.height() >= minimum)
    }

    private fun appPhotos(context: Context): Set<Uri> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return context.contentResolver.query(images, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
            arrayOf(context.packageName, "PHOTO_%"), null)?.use { rows ->
            buildSet { while (rows.moveToNext()) add(ContentUris.withAppendedId(images, rows.getLong(0))) }
        }.orEmpty()
    }

    private fun sha256(context: Context, uri: Uri): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        checkNotNull(context.contentResolver.openInputStream(uri)).use { source ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest()
    }

    private fun find(label: String, timeout: Long): AccessibilityNodeInfo =
        findNode(label, timeout, clickable = true) ?: error("Could not find enabled camera control '$label'.")

    private fun findNode(label: String, timeout: Long, clickable: Boolean): AccessibilityNodeInfo? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val until = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < until) {
            val node = automation.rootInActiveWindow?.let { findEnabled(it, label, clickable) }
            if (node != null) return node
            SystemClock.sleep(200)
        }
        return null
    }

    private fun findEnabled(node: AccessibilityNodeInfo, label: String, clickable: Boolean): AccessibilityNodeInfo? {
        if ((!clickable || (node.isEnabled && node.isClickable)) &&
            (node.contentDescription?.toString() == label || node.text?.toString() == label)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findEnabled(child, label, clickable)
            if (found != null) return found
        }
        return null
    }
}
