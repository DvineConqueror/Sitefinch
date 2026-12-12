package app.workphotolog.android

import android.view.KeyEvent
import android.content.Context
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StampTemplateSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun savedStyleFramingUsesTheCaptureRatioAndReturnsToTheSelection() {
        val style = starterTemplates.first { it.tag == "templateClock" }.template
        var previewRequests = 0
        compose.setContent {
            MaterialTheme {
                StampTemplateSheet(
                    StampTemplate(), onApply = {}, onDismiss = {},
                    library = sortedMapOf(compareBy<String> { it.lowercase() }, "Framing sample" to style),
                    captureFrameRatio = 4f / 3f, onPreviewFraming = { previewRequests++ },
                )
            }
        }
        compose.onNodeWithTag("savedStyles").performClick()
        compose.onNodeWithTag("currentFraming").assertDoesNotExist()
        compose.onNode(hasTestTag("savedStamp") and hasText("Framing sample")).performScrollTo().performClick()
        compose.onNodeWithTag("currentFraming").performClick()
        val frame = compose.onNodeWithTag("currentFramingPreview").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(4f / 3f, frame.width / frame.height, 0.02f)
        compose.runOnIdle { assertEquals(1, previewRequests) }
        pressBack()
        compose.onNodeWithText("Selected · Framing sample").assertIsDisplayed()
        compose.onNodeWithTag("currentFramingPreview").assertDoesNotExist()
    }

    @Test
    fun savedLibraryFiltersAndAppliesTheSelectedTemplate() {
        val roof = fieldKitTemplates.first().template
        val crews = fieldKitTemplates.last().template
        var applied: StampTemplate? = null
        compose.setContent {
            MaterialTheme {
                var open by rememberSaveable { mutableStateOf(true) }
                if (open) {
                    StampTemplateSheet(
                        StampTemplate(),
                        onApply = {
                            applied = it
                            open = false
                        },
                        onDismiss = { open = false },
                        library = mapOf("Roof survey" to roof, "Crew log" to crews),
                    )
                }
            }
        }
        compose.onNodeWithTag("savedStyles").performClick()
        compose.onNodeWithText("Saved templates").assertIsDisplayed()
        compose.onNodeWithTag("searchTemplates").performTextInput("roof")
        compose.onNode(hasTestTag("savedStamp") and hasText("Crew log")).assertDoesNotExist()
        val result = compose.onNode(hasTestTag("savedStamp") and hasText("Roof survey"))
        result.performClick().assertIsSelected()
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.onNodeWithTag("stampSheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(roof, applied) }
    }

    @Test
    fun fieldKitsApplyAndTheirBundledMarksSurviveReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = StampLogoStore(context)
        assertEquals(21, fieldKitTemplates.map { it.tag }.toSet().size)
        for (kit in fieldKitTemplates) {
            val restored = StampTemplate.fromJson(kit.template.toJson())
            assertEquals(kit.template, restored)
            val logo = store.loadForRender(restored.logoId)
            assertNotNull(kit.title, logo)
            logo?.recycle()
        }

        var applied: StampTemplate? = null
        compose.setContent {
            MaterialTheme {
                StampTemplateSheet(StampTemplate(), onApply = { applied = it }, onDismiss = {})
            }
        }
        compose.onNodeWithTag("fieldKitStyles").performClick()
        compose.onNodeWithTag("exploreCategorySHIPPING").performScrollTo().performClick()
        compose.onNodeWithTag("kitPatrolPost").assertDoesNotExist()
        compose.onNodeWithTag("kitParcelRoute").performScrollTo().performClick()
        compose.onNodeWithTag("editTemplate").performClick()
        compose.onNodeWithTag("stampEditorLOGO").performScrollTo().performClick()
        val logoPreview = hasContentDescription("Logo crop preview")
        compose.waitUntil(10_000) { compose.onAllNodes(logoPreview).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(logoPreview).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.runOnIdle {
            assertEquals(BuiltInStampMark.PARCEL.id, applied?.logoId)
            assertEquals(StampLayout.TICKET, applied?.layout)
        }
    }

    @Test
    fun scrollingAndBackKeepTheDraftUntilDiscarded() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme {
                var open by rememberSaveable { mutableStateOf(false) }
                Button(onClick = { open = true }) { Text("Open templates") }
                if (open) {
                    StampTemplateSheet(StampTemplate(), onApply = { open = false }, onDismiss = { open = false })
                }
            }
        }

        compose.onNodeWithText("Open templates").performClick()
        compose.onNodeWithTag("stampSheet").assertIsDisplayed()
        pressBack()
        compose.onNodeWithTag("stampSheet").assertDoesNotExist()

        compose.onNodeWithText("Open templates").performClick()
        compose.onNodeWithTag("templateCatalogScroll").performTouchInput { swipeDown(durationMillis = 100) }
        compose.onNodeWithTag("templateClock").performScrollTo().performClick()
        compose.onNodeWithTag("editTemplate").performClick()
        compose.onNodeWithTag("stampAddField").performScrollTo().performClick()
        compose.onNodeWithTag("stampShowTitle").performScrollTo().performClick()
        compose.onNodeWithTag("stampEditorScroll").performTouchInput { swipeDown(durationMillis = 100) }
        compose.onNodeWithTag("stampShowTitle").assertIsOff()
        compose.onNodeWithContentDescription("Close templates").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag("stampShowTitle").assertIsOff()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("stampHeading").assertDoesNotExist()
        if (compose.onAllNodes(hasTestTag("stampShowTitle")).fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithTag("stampAddField").performScrollTo().performClick()
        }
        compose.onNodeWithTag("stampShowTitle").assertIsOff()
        compose.onNodeWithTag("stampEditorSTYLE").performScrollTo().performClick()
        compose.onNodeWithTag("stampEditorScroll").performTouchInput { swipeDown(durationMillis = 100) }
        compose.onNodeWithText("Customize stamp").assertIsDisplayed()

        pressBack()
        compose.onNodeWithTag("editTemplate").assertIsDisplayed()
        compose.onNodeWithTag("editTemplate").performClick()
        compose.onNodeWithTag("stampAddField").performScrollTo().performClick()
        compose.onNodeWithTag("stampShowTitle").performScrollTo().assertIsOff()
        compose.onNodeWithContentDescription("Back to templates").performClick()
        compose.onNodeWithTag("editTemplate").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("Discard changes").performClick()
        compose.onNodeWithTag("stampSheet").assertDoesNotExist()

        compose.onNodeWithText("Open templates").performClick()
        compose.onNodeWithTag("editTemplate").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close templates").performClick()
        compose.onNodeWithTag("stampSheet").assertDoesNotExist()
    }

    @Test
    fun layerInspectorAppliesAndRestoresIndependentStyle() {
        val initial = StampTemplate(preset = StampPreset.FIELD_NOTE)
        var applied: StampTemplate? = null
        compose.setContent {
            MaterialTheme {
                StampTemplateSheet(initial, onApply = { applied = it }, onDismiss = {})
            }
        }
        compose.onNodeWithTag("editTemplate").performClick()
        compose.onNodeWithTag("stampEditorLAYERS").performScrollTo().performClick()
        compose.onNodeWithTag("stampSeparateLayers").performScrollTo().performClick().assertIsOn()
        compose.onNodeWithTag("stampDragGroupCLOCK").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("stampDragGroupCLOCK").assertIsSelected()
        compose.onNodeWithTag("stampLayerSize").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.4f) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("140%")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("stampLayerFontMONO").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("stampLayerColorGOLD").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.runOnIdle {
            val updated = checkNotNull(applied)
            val restored = StampTemplate.fromJson(updated.toJson())
            assertEquals(updated, restored)
            assertEquals(1.4f, restored.styleFor(StampGroup.CLOCK).scale, 0.01f)
            assertEquals(StampTypography.MONO, restored.styleFor(StampGroup.CLOCK).typography)
            assertEquals(StampTextColor.GOLD.argb, restored.styleFor(StampGroup.CLOCK).colorArgb)
            assertEquals(StampLayerStyle(), restored.styleFor(StampGroup.TITLE))
        }
    }

    @Test
    fun exploreFiltersAndAppliesAReadyMadeTemplate() {
        var selected: StampTemplate? = null
        compose.setContent {
            MaterialTheme {
                StampTemplateSheet(StampTemplate(), onApply = { selected = it }, onDismiss = {})
            }
        }
        compose.onNodeWithTag("exploreStyles").performClick()
        compose.onNodeWithTag("exploreCategoryRETAIL").performScrollTo().performClick()
        compose.onNodeWithTag("exploreShelfAudit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("exploreParcel").assertDoesNotExist()
        compose.onNodeWithTag("exploreCategorySHIPPING").performScrollTo().performClick()
        compose.onNodeWithTag("exploreParcel").performScrollTo().performClick()
        compose.onNodeWithTag("applyTemplate").performClick()
        compose.runOnIdle {
            val applied = checkNotNull(selected)
            assertEquals("Parcel delivery", applied.heading)
            assertTrue(applied.showPhotoCode)
        }
    }

    @Test
    fun customStampCanBeSavedAndReused() {
        val name = "Survey " + android.os.SystemClock.elapsedRealtime()
        val original = starterTemplates.first { it.tag == "templateClock" }.template
        var applied by mutableStateOf<StampTemplate?>(null)
        lateinit var model: WorkPhotoModel
        compose.setContent {
            model = viewModel()
            MaterialTheme {
                applied?.let {
                    StampTemplateSheet(it, onApply = {}, onDismiss = {}, library = model.stampLibrary)
                } ?: StampTemplateSheet(
                    original, onApply = { applied = it }, onDismiss = {},
                    startEditing = true, library = model.stampLibrary, onSaveTemplate = model::saveStamp,
                )
            }
        }
        try {
            compose.onNodeWithTag("stampShowTitle").performScrollTo().performClick()
            compose.onNodeWithTag("stampEditorSTYLE").performClick()
            compose.onNodeWithTag("stampLayoutPLAIN").performScrollTo().performClick()
            compose.onNodeWithTag("stampBackgroundNONE").performScrollTo().performClick()
            compose.onNodeWithTag("stampLargeClock").performScrollTo().performClick()
            compose.onNodeWithTag("stampTypographySERIF").performScrollTo().performClick()
            compose.onNodeWithTag("stampSizeLARGE").performScrollTo().performClick()
            compose.onNodeWithTag("stampExpandPreview").performClick()
            compose.onNodeWithText("Stamp preview").assertIsDisplayed()
            compose.onNodeWithTag("stampExpandedSize").performSemanticsAction(SemanticsActions.SetProgress) { it(1.4f) }
            pressBack()
            compose.onNodeWithText("Customize stamp").assertIsDisplayed()
            compose.onNodeWithTag("saveTemplateStyle").performClick()
            compose.onNodeWithTag("styleName").performTextInput(name)
            compose.onNodeWithText("Save", ignoreCase = false).performClick()
            compose.onNodeWithTag("applyTemplate").performClick()

            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val preferences = context.getSharedPreferences("camera", Context.MODE_PRIVATE)
            val library = org.json.JSONObject(checkNotNull(preferences.getString("stamp_library", null)))
            val saved = StampTemplate.fromJson(library.getString(name))
            assertEquals(applied, saved)
            assertEquals(StampLayout.PLAIN, saved.layout)
            assertEquals(StampBackground.NONE, saved.background)
            assertEquals(StampSize.LARGE, saved.size)
            assertEquals(StampTypography.SERIF, saved.typography)
            assertTrue(saved.usesLargeClock)
            assertTrue(!saved.showTitle)
            assertEquals(1.4f, saved.styleFor(StampGroup.WHOLE).scale, 0.01f)
            val card = hasTestTag("savedStamp") and hasText(name)
            compose.onNodeWithTag("savedTemplateList").performScrollToNode(card)
            compose.onNode(card).performClick()
        } finally {
            compose.runOnIdle { model.deleteStamp(name) }
        }
    }

    @Test
    fun onlyTheSelectedStampLayerMoves() {
        val geometry = StampPreviewGeometry()
        var template by mutableStateOf(StampTemplate(preset = StampPreset.FIELD_NOTE, layerEditing = true))
        var selected by mutableStateOf(StampGroup.WHOLE)
        compose.setContent {
            MaterialTheme {
                StudioPreviewFrame(
                    template,
                    Modifier.width(250.dp).height(270.dp),
                    movingGroup = selected,
                    placement = geometry,
                    onSelectLayer = { selected = it },
                    onMove = { group, offset -> template = template.withOffset(group, offset) },
                    onResize = { group, scale ->
                        template = template.withLayerStyle(group, template.styleFor(group).copy(scale = scale))
                    },
                )
            }
        }
        val start = compose.runOnIdle {
            val title = checkNotNull(geometry.groups[StampGroup.TITLE])
            Offset(title.centerX(), title.centerY())
        }
        val canvas = compose.onNodeWithTag("stampDragCanvas")
        canvas.performTouchInput { click(start) }
        compose.runOnIdle { assertEquals(StampGroup.TITLE, selected) }
        val clock = compose.runOnIdle {
            val bounds = checkNotNull(geometry.groups[StampGroup.CLOCK])
            Offset(bounds.centerX(), bounds.centerY())
        }
        canvas.performTouchInput {
            down(clock)
            moveBy(Offset(0f, -height * 0.18f))
            up()
        }
        compose.runOnIdle {
            assertEquals(StampGroup.TITLE, selected)
            assertEquals(StampOffset(), template.offsetFor(StampGroup.TITLE))
            assertEquals(StampOffset(), template.offsetFor(StampGroup.CLOCK))
        }
        canvas.performTouchInput {
            down(start)
            moveBy(Offset(0f, -height * 0.15f))
            moveBy(Offset(0f, -height * 0.15f))
            up()
        }
        compose.runOnIdle {
            assertEquals(StampGroup.TITLE, selected)
            assertTrue(template.offsetFor(StampGroup.TITLE).y < -0.10f)
            assertEquals(StampOffset(), template.offsetFor(StampGroup.CLOCK))
        }
        val movedTitle = compose.runOnIdle {
            val bounds = checkNotNull(geometry.groups[StampGroup.TITLE])
            Offset(bounds.centerX(), bounds.centerY())
        }
        canvas.performTouchInput {
            pinch(
                start0 = movedTitle - Offset(4f, 0f), end0 = movedTitle - Offset(9f, 0f),
                start1 = movedTitle + Offset(4f, 0f), end1 = movedTitle + Offset(9f, 0f),
            )
        }
        compose.runOnIdle {
            assertTrue(template.styleFor(StampGroup.TITLE).scale > 1.2f)
            assertEquals(1f, template.styleFor(StampGroup.CLOCK).scale)
        }
        val resizedTitle = compose.runOnIdle {
            val bounds = checkNotNull(geometry.groups[StampGroup.TITLE])
            Offset(bounds.centerX(), bounds.centerY())
        }
        canvas.performTouchInput {
            pinch(
                start0 = resizedTitle - Offset(12f, 0f), end0 = resizedTitle - Offset(2f, 0f),
                start1 = resizedTitle + Offset(12f, 0f), end1 = resizedTitle + Offset(2f, 0f),
            )
        }
        compose.runOnIdle {
            assertEquals(0.5f, template.styleFor(StampGroup.TITLE).scale)
            assertEquals(1f, template.styleFor(StampGroup.CLOCK).scale)
        }
    }

    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    }
}
