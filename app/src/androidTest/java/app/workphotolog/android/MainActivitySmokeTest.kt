package app.workphotolog.android

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA)).around(compose)

    @Test
    fun cameraZoomPresetUpdatesTheViewfinder() {
        waitForShutter()
        compose.onNodeWithTag("cameraZoom").performClick()
        compose.onNodeWithText("1.5×").performClick()
        val preset = hasTestTag("cameraZoom") and hasContentDescription("Camera zoom, 1.5×")
        compose.waitUntil(5_000) { compose.onAllNodes(preset).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun cameraProjectsAndSavedOriginalOpen() {
        val name = "North roof " + SystemClock.elapsedRealtime()
        compose.onNodeWithText("Sitefinch").assertIsDisplayed()
        compose.onNodeWithTag("shutter").assertIsDisplayed()
        compose.onNodeWithTag("projectPicker").assertIsDisplayed()
        waitForShutter()
        captureScreenshot("smoke-camera.png")

        compose.onNodeWithTag("projectPicker").performClick()
        compose.onNodeWithText("Projects").assertIsDisplayed()
        captureScreenshot("smoke-projects.png")
        createProject(name)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = PhotoRepository(context)
        val photo = runBlocking {
            val project = withTimeout(10_000) { repository.projects.first { rows -> rows.any { it.name == name } } }
                .first { it.name == name }
            val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
            try {
                val earlier = repository.newCaptureFile()
                bitmap.eraseColor(Color.rgb(131, 92, 54))
                earlier.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                repository.saveCapture(
                    CaptureDraft(earlier, project.id, System.currentTimeMillis() - 60_000, 0, "Roof before inspection", null),
                )
                val fixture = repository.newCaptureFile()
                bitmap.eraseColor(Color.rgb(96, 114, 79))
                fixture.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                repository.saveCapture(
                    CaptureDraft(fixture, project.id, System.currentTimeMillis(), 0, "Inspected roof flashing", null),
                )
            } finally {
                bitmap.recycle()
            }
        }

        val originalFile = repository.originalFile(photo)
        val originalBytes = originalFile.readBytes()
        val png = createStampPng(context, originalFile,
            stampDetails(name, photo.note, photo.takenAtMillis, 0, null))
        try {
            val image = checkNotNull(android.graphics.BitmapFactory.decodeFile(png.path))
            try {
                assertEquals(640, image.width)
                assertEquals(480, image.height)
                assertTrue(image.hasAlpha())
                assertEquals(Color.TRANSPARENT, image.getPixel(image.width / 2, image.height / 2))
            } finally {
                image.recycle()
            }
            assertArrayEquals(originalBytes, originalFile.readBytes())
        } finally {
            png.delete()
        }

        compose.onNodeWithText("Album").performClick()
        waitForText("Inspected roof flashing")
        compose.onNodeWithTag("albumGallery").assertIsDisplayed()
        captureScreenshot("smoke-album-gallery.png")
        compose.onNodeWithText("Inspected roof flashing").performSemanticsAction(SemanticsActions.OnClick)
        waitForText("1 of 2")
        compose.onNodeWithTag("photoGallery").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("galleryImage")).fetchSemanticsNodes().isNotEmpty() }
        captureScreenshot("smoke-photo-viewer.png")
        val fullImage = compose.onNodeWithTag("galleryImage")
        fullImage.performTouchInput { doubleClick() }
        fullImage.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "250% zoom"))
        fullImage.performTouchInput { doubleClick() }
        fullImage.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100% zoom"))
        compose.onNodeWithTag("galleryPager").performTouchInput { swipeLeft() }
        waitForText("2 of 2")
        compose.onNodeWithContentDescription("Previous photo").performClick()
        waitForText("1 of 2")
        compose.onNodeWithText("Add stamp").performClick()
        compose.onNodeWithText("Time & place").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Stamp options").performClick()
        compose.onNodeWithText("Export stamp PNG").assertIsDisplayed()
        captureScreenshot("smoke-stamp-export.png")
        compose.onNodeWithText("Edit job note").performClick()
        compose.onNodeWithText("Apply note").performClick()
        compose.onNodeWithTag("stampEditorDETAILS").performClick()
        val editTime = compose.onNodeWithText("Edit date and time")
        editTime.performScrollTo().performClick()
        captureScreenshot("smoke-stamp-date-picker.png")
        acceptPicker()
        captureScreenshot("smoke-stamp-time-picker.png")
        acceptPicker()
        compose.onNodeWithText("Use recorded time").performScrollTo().assertIsDisplayed()
        captureScreenshot("smoke-stamp-edited-time.png")
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithText("Use recorded time").assertDoesNotExist()
        compose.onNodeWithTag("saveGalleryStamp").assertIsDisplayed()
        compose.onNodeWithText("Before").performClick()
        compose.onNodeWithText("After").assertIsDisplayed().performClick()
        compose.onNodeWithTag("saveGalleryStamp").performClick()
        compose.onNodeWithText("Keep a copy in this album").performClick()
        compose.onNodeWithText("Save", ignoreCase = false).performClick()
        waitForText("Edited stamp")
        waitForText("1 of 3")
        compose.onNodeWithText("Photo details").performClick()
        compose.onNodeWithText("Photo details").assertIsDisplayed()
        compose.onNodeWithText(photo.id).assertDoesNotExist()
        val codeToggle = compose.onNodeWithText("Show local photo code")
        codeToggle.performScrollTo().performClick()
        compose.onNodeWithText(photo.id).performScrollTo().assertIsDisplayed()
        codeToggle.performScrollTo().performClick()
        compose.onNodeWithText(photo.id).assertDoesNotExist()
        captureScreenshot("smoke-photo.png")
        compose.onNodeWithText("Check original file").performScrollTo().performClick()
        waitForText("Original matches its saved SHA-256 hash.")
        compose.onNodeWithText("Share original").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Edit stamp").performScrollTo().performClick()
        compose.onNodeWithTag("templateClock").performScrollTo().performClick()
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.onNodeWithText("Share stamped copy").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cameraCapturesAndSavesAnOriginal() {
        val name = "Camera capture " + SystemClock.elapsedRealtime()
        compose.onNodeWithTag("projectPicker").performClick()
        createProject(name)
        compose.onNodeWithTag("templates").performClick()
        compose.onNodeWithTag("templateClean").performScrollTo().performClick()
        compose.onNodeWithTag("applyTemplate").performClick()
        waitForShutter()
        compose.onNodeWithTag("photoAspectRatio").performClick()
        compose.onNodeWithTag("photoRatioSQUARE").performClick()
        waitForShutter()
        val frame = compose.onNodeWithTag("captureFrame").fetchSemanticsNode().boundsInRoot
        assertEquals(1f, frame.width / frame.height, 0.02f)
        compose.onNodeWithTag("shutter").performClick()
        waitForText("Clean photo saved to Gallery", 25_000)
        val preview = hasContentDescription("Clean photo preview")
        compose.waitUntil(10_000) { compose.onAllNodes(preview).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("shareQuickPhoto").assertIsDisplayed()
        captureScreenshot("smoke-quick-photo.png")
        compose.onNodeWithTag("viewQuickPhoto").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("photoGallery")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("photoGallery").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close photo viewer").performClick()
        compose.onNodeWithText("Photo details").performClick()
        waitForText("Photo details")

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = PhotoRepository(context)
        runBlocking {
            val project = withTimeout(10_000) { repository.projects.first { rows -> rows.any { it.name == name } } }
                .first { it.name == name }
            val photo = withTimeout(10_000) { repository.photos(project.id).first { it.isNotEmpty() } }.single()
            val jpeg = repository.originalFile(photo)
            assertTrue(jpeg.length() > 2)
            assertTrue(repository.checkOriginal(photo))
            val gallery = GalleryPhotos(context)
            val galleryUri = withTimeout(10_000) {
                var item = gallery.find(photo)
                while (item == null) {
                    delay(50)
                    item = gallery.find(photo)
                }
                item
            }
            try {
                val galleryBytes = checkNotNull(context.contentResolver.openInputStream(galleryUri)).use { it.readBytes() }
                assertArrayEquals(jpeg.readBytes(), galleryBytes)
                assertEquals(galleryUri, gallery.publish(photo, jpeg))
            } finally {
                context.contentResolver.delete(galleryUri, null, null)
            }
            assertNull(photo.location)
            assertNull(ExifInterface(jpeg).latLong)
            val bitmap = decodeJpeg(jpeg, 320)
            try {
                val previewRatio = frame.width / frame.height
                val photoRatio = bitmap.width.toFloat() / bitmap.height
                assertTrue("Photo ratio $photoRatio should match preview ratio $previewRatio",
                    abs(previewRatio - photoRatio) < 0.02f)
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test
    fun shutterSavesSelectedStampToGalleryAndOffersImmediateSharing() {
        val name = "Stamped Gallery " + SystemClock.elapsedRealtime()
        compose.onNodeWithTag("projectPicker").performClick()
        createProject(name)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[WorkPhotoModel::class.java] }
        val stamp = starterTemplates.first { it.tag == "templateClock" }.template.copy(showPhotoCode = true)
        compose.runOnIdle { model.applyStampTemplate(stamp) }
        try {
            waitForShutter()
            compose.onNodeWithTag("shutter").performClick()
            waitForText("Stamped copy saved to Gallery", 25_000)
            val preview = hasContentDescription("Stamped photo preview")
            compose.waitUntil(10_000) { compose.onAllNodes(preview).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("shareQuickPhoto").assertIsDisplayed()
            captureScreenshot("smoke-quick-stamped.png")

            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val repository = PhotoRepository(context)
            runBlocking {
                val project = withTimeout(10_000) { repository.projects.first { it.any { row -> row.name == name } } }
                    .single { it.name == name }
                val photo = withTimeout(10_000) { repository.photos(project.id).first { it.isNotEmpty() } }.single()
                val original = repository.originalFile(photo)
                val template = StampTemplate.fromJson(photo.stampJson)
                assertEquals(StampLayout.CLOCK, template.layout)
                assertTrue(template.showPhotoCode)
                val gallery = GalleryPhotos(context)
                val uri = checkNotNull(gallery.find(photo, stamped = true))
                val expected = createStampedCopy(context, original, stampDetails(
                    name, photo.note, photo.takenAtMillis, photo.utcOffsetMinutes, photo.location, template,
                ))
                try {
                    val galleryBytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
                    assertArrayEquals(expected.readBytes(), galleryBytes)
                    assertTrue(!original.readBytes().contentEquals(galleryBytes))
                    assertNull(gallery.find(photo))
                    assertTrue(repository.checkOriginal(photo))
                } finally {
                    expected.delete()
                    context.contentResolver.delete(uri, null, null)
                }
            }
            compose.onNodeWithText("Photo saved").performTouchInput {
                swipe(center, center + Offset(0f, 220f), durationMillis = 180)
            }
            val dismissPreview = hasContentDescription("Dismiss photo preview")
            compose.waitUntil(5_000) { compose.onAllNodes(dismissPreview).fetchSemanticsNodes().isEmpty() }
            waitForShutter()
        } finally {
            val dismissPreview = hasContentDescription("Dismiss photo preview")
            if (compose.onAllNodes(dismissPreview).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNode(dismissPreview).performClick()
                compose.waitForIdle()
            }
            compose.runOnIdle { model.applyStampTemplate(StampTemplate()) }
        }
    }

    @Test
    fun locationStatusReflectsTheStampWithoutBlockingCapture() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[WorkPhotoModel::class.java] }
        val (previousStamp, previousLocation) = compose.runOnIdle { model.stampTemplate to model.useLocation }
        try {
            compose.runOnIdle {
                model.setLocation(false)
                model.applyStampTemplate(StampTemplate())
            }
            waitForShutter()
            compose.onNodeWithText("Location off").assertIsDisplayed()
            compose.onNodeWithText("Unable to get location").assertDoesNotExist()

            compose.runOnIdle {
                model.applyStampTemplate(StampTemplate(preset = StampPreset.SITE_VISIT, showCoordinates = true))
            }
            waitForShutter()
            compose.onNodeWithText("Stamp missing location").assertIsDisplayed()
            compose.onNodeWithText("Location off").assertDoesNotExist()
        } finally {
            compose.runOnIdle {
                model.applyStampTemplate(previousStamp)
                model.setLocation(previousLocation)
            }
        }
    }

    @Test
    fun cameraControlsStayAccessibleWithLargeTextDarkThemeAndReducedMotion() {
        val fontScale = shell("settings get system font_scale")
        val animationScale = shell("settings get global animator_duration_scale")
        val nightMode = shell("cmd uimode night").substringAfterLast(' ').trim()
        check(nightMode in listOf("yes", "no", "auto", "custom"))
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[WorkPhotoModel::class.java] }
        val previousStamp = compose.runOnIdle { model.stampTemplate }

        try {
            compose.runOnIdle { model.applyStampTemplate(StampTemplate()) }
            shell("settings put system font_scale 1.5")
            shell("settings put global animator_duration_scale 0")
            shell("cmd uimode night yes")
            compose.waitUntil(15_000) {
                val configuration = compose.activity.resources.configuration
                configuration.fontScale >= 1.5f &&
                    (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }
            assertTrue(shell("settings get global animator_duration_scale").toFloat() == 0f)
            waitForShutter()
            compose.onNodeWithTag("projectPicker").assertIsDisplayed()
            compose.onNodeWithText("Album").assertIsDisplayed()
            compose.onNodeWithText("Location off").assertIsDisplayed()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            compose.waitUntil(5_000) { automation.rootInActiveWindow.hasVisibleLabel("Take photo") }
            captureScreenshot("smoke-camera-accessibility.png")
        } finally {
            restoreSetting("system font_scale", fontScale)
            restoreSetting("global animator_duration_scale", animationScale)
            shell("cmd uimode night $nightMode")
            compose.runOnIdle { model.applyStampTemplate(previousStamp) }
        }
    }

    private fun AccessibilityNodeInfo?.hasVisibleLabel(label: String): Boolean {
        if (this == null) return false
        if (isVisibleToUser && contentDescription?.toString() == label) return true
        return (0 until childCount).any { getChild(it).hasVisibleLabel(label) }
    }

    private fun restoreSetting(key: String, value: String) {
        if (value == "null") shell("settings delete $key") else shell("settings put $key $value")
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText().trim() }
    }

    @Test
    fun recordsAPlayableLandscapeClipWithTheStampInItsSelectedCorner() {
        val scenario = compose.activityRule.scenario
        val previousOrientation = compose.activity.requestedOrientation
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(15_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        val name = "Video sample " + SystemClock.elapsedRealtime()
        try {
            compose.onNodeWithTag("projectPicker").performClick()
            createProject(name)
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[WorkPhotoModel::class.java] }
            compose.runOnIdle {
                model.applyStampTemplate(StampTemplate(
                    preset = StampPreset.SITE_VISIT,
                    heading = "Clip stamp",
                    position = StampPosition.BOTTOM_RIGHT,
                    background = StampBackground.SOLID,
                    primaryColorArgb = 0xffc000a0.toInt(),
                ))
            }
            waitForShutter()
            compose.onNodeWithTag("landscapeCaptureRail").assertIsDisplayed()
            val photoFrame = compose.onNodeWithTag("captureFrame").fetchSemanticsNode().boundsInRoot
            assertEquals(4f / 3f, photoFrame.width / photoFrame.height, 0.02f)
            captureScreenshot("landscape-camera-rail.png")
            compose.onNodeWithTag("videoMode").performClick()
            waitForShutter()
            compose.onNodeWithTag("shutter").performClick()
            compose.waitUntil(25_000) {
                compose.runOnUiThread { (model.recordingStatus?.elapsedSeconds ?: 0L) >= 1L }
            }
            compose.onNodeWithTag("shutter").performClick()
            waitForText("Review clip", 25_000)
            compose.onNodeWithTag("saveOriginal").assertIsDisplayed().performClick()
            waitForText("Clip details")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val repository = PhotoRepository(context)
            runBlocking {
                val project = withTimeout(10_000) { repository.projects.first { rows -> rows.any { it.name == name } } }
                    .first { it.name == name }
                val clip = withTimeout(10_000) { repository.photos(project.id).first { it.isNotEmpty() } }.single()
                assertTrue(clip.isVideo)
                assertTrue(StampTemplate.fromJson(clip.stampJson).preset == StampPreset.SITE_VISIT)
                assertTrue(repository.checkOriginal(clip))
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(repository.originalFile(clip).absolutePath)
                    val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    assertTrue((duration ?: 0) > 0)
                    val frame = checkNotNull(reader.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST))
                    try {
                        assertTrue("Recorded clip should be landscape", frame.width > frame.height)
                        val panel = frame.getPixel(frame.width * 9 / 10, frame.height * 9 / 10)
                        assertTrue(
                            "The encoded frame should show the magenta stamp in the bottom right",
                            Color.red(panel) > 125 && Color.blue(panel) > 95 && Color.green(panel) < 70,
                        )
                    } finally {
                        frame.recycle()
                    }
                } finally {
                    reader.release()
                }
            }
        } finally {
            scenario.onActivity {
                val model = ViewModelProvider(it)[WorkPhotoModel::class.java]
                model.stopVideo()
                model.applyStampTemplate(StampTemplate())
                it.requestedOrientation = previousOrientation
            }
        }
    }

    @Test
    fun captureTemplatesFollowProjectsAndAppearancePersists() {
        val suffix = SystemClock.elapsedRealtime()
        val first = "A field project $suffix"
        val second = "B field project $suffix"
        compose.onNodeWithTag("projectPicker").performClick()
        createProject(first)
        compose.onNodeWithTag("templates").performClick()
        compose.onNodeWithTag("templateClock").performScrollTo().performClick()
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.onNode(hasTestTag("templates") and hasText("Time & place")).assertIsDisplayed()

        compose.onNodeWithTag("projectPicker").performClick()
        createProject(second)
        compose.onNode(hasTestTag("templates") and hasText("Clean photo")).assertIsDisplayed()
        compose.onNodeWithTag("projectPicker").performClick()
        compose.onNodeWithText(first).performClick()
        compose.onNode(hasTestTag("templates") and hasText("Time & place")).assertIsDisplayed()

        compose.onNodeWithContentDescription("Photo settings").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithText("Harbor blue").performClick()
        captureScreenshot("smoke-appearance-dark.png")
        compose.onNodeWithContentDescription("Close settings").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNode(hasTestTag("templates") and hasText("Time & place")).assertIsDisplayed()

        val preferences = compose.activity.getSharedPreferences("camera", android.content.Context.MODE_PRIVATE)
        assertEquals("DARK", preferences.getString("appearance", null))
        assertEquals("HARBOR", preferences.getString("palette", null))
        compose.onNodeWithContentDescription("Photo settings").performClick()
        compose.onNodeWithText("Device").performClick()
        compose.onNodeWithText("Finch green").performClick()
        compose.onNodeWithContentDescription("Close settings").performClick()
    }

    private fun acceptPicker() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        compose.waitUntil(5_000) {
            automation.rootInActiveWindow?.findAccessibilityNodeInfosByText("OK")
                ?.any { it.isClickable && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
        }
        compose.waitForIdle()
    }

    private fun createProject(name: String) {
        compose.onNodeWithText("New project").performClick()
        compose.onNodeWithTag("newProjectName").performTextInput(name)
        compose.onNodeWithText("Create project").performClick()
        val camera = hasTestTag("projectPicker") and isEnabled()
        compose.waitUntil(15_000) { compose.onAllNodes(camera).fetchSemanticsNodes().isNotEmpty() }
        waitForText(name)
    }

    private fun waitForShutter() {
        val enabledShutter = hasTestTag("shutter") and isEnabled()
        compose.waitUntil(25_000) { compose.onAllNodes(enabledShutter).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForText(label: String, timeoutMillis: Long = 10_000) {
        val matcher = hasText(label)
        compose.waitUntil(timeoutMillis) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun captureScreenshot(name: String) {
        val outputPath = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        compose.waitForIdle()
        val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        try {
            val directory = File(outputPath)
            if (directory.isDirectory || directory.mkdirs()) {
                File(directory, name).outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        } finally {
            screenshot.recycle()
        }
    }
}
