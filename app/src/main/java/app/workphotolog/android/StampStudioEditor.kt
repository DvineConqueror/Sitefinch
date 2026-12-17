package app.workphotolog.android

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class StampPreview(
    val image: Bitmap? = null,
    val project: String,
    val note: String,
    val time: Long,
    val offset: Int,
    val location: LocationFix? = null,
    val photoCode: String? = null,
    val headingDegrees: Float? = null,
    val recordedAddress: Map<AddressPart, String> = emptyMap(),
    val editedTime: Boolean = false,
)

private enum class StudioSection(val label: String) {
    DETAILS("Details"), LAYERS("Layers"), STYLE("Style"), LOGO("Logo"),
}

private val sampleStampLocation = LocationFix(16.045, 120.343, 12.0, 0, "precise", altitudeMeters = 24.0)

@Composable
private fun StampLayerInspector(
    template: StampTemplate,
    group: StampGroup,
    onTransform: ((StampTemplate) -> StampTemplate) -> Unit,
    showSize: Boolean = true,
) {
    val style = template.styleFor(group)
    fun update(transform: (StampLayerStyle) -> StampLayerStyle) {
        onTransform { draft -> draft.withLayerStyle(group, transform(draft.styleFor(group))) }
    }
    FinchRule()
    Row(verticalAlignment = Alignment.CenterVertically) {
        FinchText(group.label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        FinchTextButton(
            onClick = {
                onTransform { draft ->
                    val reset = draft.withLayerStyle(group, StampLayerStyle())
                    if (group == StampGroup.MAP) reset.copy(mapZoom = 1f) else reset
                }
            },
            enabled = style != StampLayerStyle() || (group == StampGroup.MAP && template.mapZoom != 1f),
        ) { FinchText("Reset style") }
    }
    if (showSize) StampPercentSlider("Size", style.scale, 0.5f..2f, "stampLayerSize") { scale -> update { it.copy(scale = scale) } }
    if (group == StampGroup.WHOLE) return
    StampPercentSlider("Opacity", style.opacity, 0f..1f, "stampLayerOpacity") { opacity -> update { it.copy(opacity = opacity) } }
    when (group) {
        StampGroup.MAP -> StampPercentSlider("Map zoom", template.mapZoom, 0.6f..2f, "stampMapZoom") {
            onTransform { draft -> draft.copy(mapZoom = it) }
        }
        StampGroup.LOGO -> Unit
        else -> {
            StudioHeading("Font")
            ChoiceChips(listOf(null) + StampTypography.entries, style.typography,
                { it?.label ?: "Template" }, { "stampLayerFont" + (it?.name ?: "DEFAULT") },
            ) { typography -> update { it.copy(typography = typography) } }
            StudioHeading("Text color")
            ChoiceChips(listOf(null) + StampTextColor.entries,
                StampTextColor.entries.find { it.argb == style.colorArgb },
                { it?.label ?: "Template" }, { "stampLayerColor" + (it?.name ?: "DEFAULT") },
            ) { color -> update { it.copy(colorArgb = color?.argb) } }
        }
    }
}

@Composable
internal fun StampStudioEditor(
    template: StampTemplate,
    onChange: (StampTemplate) -> Unit,
    modifier: Modifier = Modifier,
    preview: StampPreview? = null,
    expanded: Boolean = false,
    onExpand: (Boolean) -> Unit = {},
    onTransform: ((StampTemplate) -> StampTemplate) -> Unit,
    landscape: Boolean = false,
    controlsOnLeft: Boolean = false,
    onChangeControlSide: () -> Unit = {},
    landscapeActions: @Composable () -> Unit = {},
    sampleMap: Boolean = true,
    showPlacementHint: Boolean = false,
    customDetails: @Composable () -> Unit = {},
) {
    var section by rememberSaveable { mutableStateOf(if (template.layerEditing) StudioSection.LAYERS else StudioSection.DETAILS) }
    var movingGroup by rememberSaveable { mutableStateOf(StampGroup.WHOLE) }
    val placement = remember { StampPreviewGeometry() }
    val context = LocalContext.current
    val store = remember(context) { StampLogoStore(context) }
    var importing by remember { mutableStateOf(false) }
    var logoError by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentTemplate by rememberUpdatedState(template)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            logoError = false
            importing = true
            scope.launch {
                try {
                    val id = store.importLogo(uri)
                    onChange(currentTemplate.copy(logoId = id, logoZoom = 1f))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    logoError = true
                } finally {
                    importing = false
                }
            }
        }
    }
    val logo = rememberStampLogo(template.logoId)
    val movableGroups = buildSet {
        add(StampGroup.WHOLE)
        if (!template.layerEditing) add(StampGroup.DETAILS)
        if (logo != null && template.showLogo) add(StampGroup.LOGO)
        if (template.showTime) add(StampGroup.CLOCK)
        if (template.showMap) add(StampGroup.MAP)
        if (template.layerEditing) {
            if (template.showTitle) add(StampGroup.TITLE)
            if (template.projectVisible) add(StampGroup.PROJECT)
            if (template.showCompany) add(StampGroup.COMPANY)
            if (template.showEmployeeName) add(StampGroup.EMPLOYEE)
            if (template.showEmployeeNumber) add(StampGroup.EMPLOYEE_NUMBER)
            if (template.showSite) add(StampGroup.SITE)
            if (template.showAddress) add(StampGroup.ADDRESS)
            if (template.showCoordinates) add(StampGroup.COORDINATES)
            if (template.showAltitude) add(StampGroup.ALTITUDE)
            if (template.showCompass) add(StampGroup.COMPASS)
            if (template.showWeather) add(StampGroup.WEATHER)
            if (template.showTags) add(StampGroup.TAGS)
            if (template.showNote) add(StampGroup.NOTE)
            if (template.showStyledNote) add(StampGroup.STYLED_NOTE)
            if (template.showBusinessCard) add(StampGroup.CONTACT)
            if (template.showPhotoCode) add(StampGroup.PHOTO_CODE)
        }
    }
    val selectedGroup = movingGroup.takeIf { it in movableGroups } ?: StampGroup.WHOLE

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val editingPlacement = expanded || section != StudioSection.LOGO
        val hasPreviewRoom = maxHeight >= 430.dp && LocalDensity.current.fontScale < 1.4f
        val pinPreview = hasPreviewRoom
        val previewHeight = when {
            !hasPreviewRoom -> if (section == StudioSection.DETAILS) 214.dp else 170.dp
            section == StudioSection.LAYERS || section == StudioSection.DETAILS ->
                minOf(310.dp, maxHeight * 0.48f)
            section == StudioSection.STYLE -> minOf(170.dp, maxHeight * 0.34f)
            else -> 170.dp
        }
        val mainScroll = rememberScrollState()
        val styleScroll = rememberScrollState()
        val appearance: @Composable () -> Unit = {
            StampPlacementControls(template, selectedGroup, movableGroups, placement, { movingGroup = it }, onChange)
            if (section == StudioSection.LAYERS) {
                FinchTextButton(onClick = { section = StudioSection.DETAILS }) { FinchText("Choose fields") }
                StampToggle("Separate text layers", template.layerEditing, "stampSeparateLayers",
                    detail = "Move and style each field on its own.",
                ) { onChange(template.copy(layerEditing = it)) }
                StampToggle("Show map", template.showMap, "stampLayersShowMap") {
                    onChange(template.copy(showMap = it))
                    if (it) movingGroup = StampGroup.MAP
                }
            }
            if (section == StudioSection.LAYERS) {
                key(selectedGroup) { StampLayerInspector(template, selectedGroup, onTransform, showSize = !landscape) }
                when (selectedGroup) {
                    StampGroup.LOGO -> FinchTextButton(onClick = { section = StudioSection.LOGO }) {
                        FinchText("Edit logo and crop")
                    }
                    StampGroup.STYLED_NOTE -> StampField("Custom text", template.styledNote, "stampLayerCustomText",
                        maxCharacters = 160,
                    ) { onChange(template.copy(styledNote = it)) }
                    StampGroup.MAP -> if (preview != null && preview.location == null) {
                        FinchText(
                            "This is a sample map. Captures use your recorded location.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else Unit
                    StampGroup.ADDRESS, StampGroup.CONTACT -> FinchTextButton(onClick = { section = StudioSection.DETAILS }) {
                        FinchText("Edit fields in Details")
                    }
                    else -> Unit
                }
            }
            if (section == StudioSection.STYLE) {
                StampAppearanceEditor(template, logo, { section = StudioSection.LOGO }, onChange)
            }
        }
        val renderPreview: @Composable (Modifier) -> Unit = { canvasModifier ->
            StudioPreviewFrame(
                template,
                canvasModifier,
                logo = logo,
                preview = preview,
                movingGroup = selectedGroup.takeIf { editingPlacement },
                placement = placement,
                onMove = { group, offset -> onChange(currentTemplate.withOffset(group, offset)) },
                onResize = { group, scale ->
                    onTransform { draft -> draft.withLayerStyle(group, draft.styleFor(group).copy(scale = scale)) }
                },
                showSampleMap = sampleMap,
                onSelectLayer = if (editingPlacement && (expanded || section != StudioSection.STYLE)) {
                    { group -> movingGroup = group }
                } else null,
            )
        }
        if (landscape) {
            val railWidth = minOf(if (expanded) 224.dp else 264.dp, maxWidth * 0.44f)
            Row(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val controls: @Composable () -> Unit = {
                    Column(
                        Modifier.width(railWidth).fillMaxHeight().testTag("landscapeStampControls"),
                    ) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().testTag("stampEditorScroll").verticalScroll(styleScroll),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!expanded) FinchTabs(
                                items = StudioSection.entries, active = section,
                                label = StudioSection::label,
                                modifierFor = { Modifier.testTag("stampEditor" + it.name) },
                                onSelect = { section = it },
                            )
                            if (editingPlacement) {
                                StampPlacementControls(template, selectedGroup, movableGroups, placement,
                                    { movingGroup = it }, onChange, compact = true,
                                    controlsOnLeft = controlsOnLeft, onChangeControlSide = onChangeControlSide)
                                StampPercentSlider("Size", template.styleFor(selectedGroup).scale, 0.5f..2f,
                                    if (expanded) "stampExpandedSize" else "stampThumbSize",
                                ) { scale ->
                                    onTransform { draft ->
                                        draft.withLayerStyle(selectedGroup, draft.styleFor(selectedGroup).copy(scale = scale))
                                    }
                                }
                            }
                            if (!expanded) when (section) {
                                StudioSection.DETAILS -> StampDetailsEditor(template, preview, onChange, customDetails)
                                StudioSection.LAYERS, StudioSection.STYLE -> appearance()
                                StudioSection.LOGO -> StampLogoEditor(
                                    template, logo, importing, logoError,
                                    onPick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    onChange = onChange,
                                )
                            }
                        }
                        FinchRule()
                        landscapeActions()
                    }
                }
                if (controlsOnLeft) controls()
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (!expanded) Row(verticalAlignment = Alignment.CenterVertically) {
                        FinchText(when {
                            preview == null -> "Sample preview"
                            template.showMap && preview.location == null -> "Capture preview · Sample map"
                            else -> "Capture preview"
                        },
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        FinchTextButton(onClick = { onExpand(true) }, modifier = Modifier.testTag("stampExpandPreview")) {
                            FinchText("Expand")
                        }
                    }
                    renderPreview(Modifier.fillMaxWidth().weight(1f))
                }
                if (!controlsOnLeft) controls()
            }
            return@BoxWithConstraints
        }
        Column(
            Modifier.fillMaxWidth()
                .then(if (pinPreview) Modifier else Modifier.testTag("stampEditorScroll").verticalScroll(mainScroll))
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FinchText(
                    when {
                        preview == null -> "Sample preview"
                        template.showMap && preview.location == null -> "Capture preview · Sample map"
                        else -> "Capture preview"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FinchTextButton(onClick = { onExpand(!expanded) }, modifier = Modifier.testTag("stampExpandPreview")) {
                    FinchText(if (expanded) "Collapse" else "Expand")
                }
            }
            renderPreview(Modifier.fillMaxWidth().then(
                if (expanded && pinPreview) Modifier.weight(1f)
                else Modifier.height(if (expanded) 240.dp else previewHeight),
            ))
            if (showPlacementHint && editingPlacement) {
                FinchText(
                    "${selectedGroup.label} · Tap to select, drag to move, pinch to resize",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                StampPlacementControls(template, selectedGroup, movableGroups, placement, { movingGroup = it }, onChange)
                StampPercentSlider("Size", template.styleFor(selectedGroup).scale, 0.5f..2f, "stampExpandedSize") { scale ->
                    onTransform { draft ->
                        draft.withLayerStyle(selectedGroup, draft.styleFor(selectedGroup).copy(scale = scale))
                    }
                }
                return@Column
            }
            FinchTabs(
                items = StudioSection.entries,
                active = section,
                label = StudioSection::label,
                modifierFor = { Modifier.testTag("stampEditor" + it.name) },
                onSelect = { section = it },
            )
            if (section == StudioSection.LAYERS && !showPlacementHint) {
                FinchText(
                    "Tap to select. Drag to move or pinch to resize.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FinchRule()
            when (section) {
                StudioSection.DETAILS -> Column(
                    Modifier.then(if (pinPreview) Modifier.weight(1f, fill = false)
                        .testTag("stampEditorScroll").verticalScroll(mainScroll) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { StampDetailsEditor(template, preview, onChange, customDetails) }
                StudioSection.LAYERS, StudioSection.STYLE -> {
                    if (pinPreview) {
                        Column(
                            Modifier.weight(1f, fill = false).testTag("stampEditorScroll").verticalScroll(styleScroll),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            content = { appearance() },
                        )
                    } else {
                        appearance()
                    }
                }
                StudioSection.LOGO -> Column(
                    Modifier.then(if (pinPreview) Modifier.weight(1f, fill = false)
                        .testTag("stampEditorScroll").verticalScroll(mainScroll) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StampLogoEditor(
                        template, logo, importing, logoError,
                        onPick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onChange = onChange,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StudioPreviewFrame(
    template: StampTemplate,
    modifier: Modifier,
    compact: Boolean = false,
    logo: Bitmap? = null,
    preview: StampPreview? = null,
    movingGroup: StampGroup? = null,
    onMove: (StampGroup, StampOffset) -> Unit = { _, _ -> },
    placement: StampPreviewGeometry? = null,
    sampleSubject: String? = null,
    onSelectLayer: ((StampGroup) -> Unit)? = null,
    showSampleMap: Boolean = false,
    sampleImage: Bitmap? = null,
    onResize: ((StampGroup, Float) -> Unit)? = null,
    matchFrame: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 10.dp else 14.dp)
    val image = preview?.image ?: sampleImage
    val mapFix = preview?.location ?: sampleStampLocation.takeIf { preview == null || showSampleMap }
    val map = rememberStampMap(template.showMap, mapFix, template.mapZoom, template.onlineMap && preview?.location != null)
    val details = remember(template, logo, compact, preview, map, sampleSubject) {
        val source = preview ?: StampPreview(
            project = sampleSubject ?: if (compact) "North roof" else "North roof inspection",
            note = if (sampleSubject != null) "" else if (compact) "Flashing checked" else "Flashing inspected",
            time = 1_794_302_520_000L,
            offset = 0,
            location = sampleStampLocation,
            photoCode = "A1B2C3D4",
            headingDegrees = 42f,
            recordedAddress = if (sampleSubject != null) mapOf(AddressPart.CITY to "Harbor District") else emptyMap(),
        )
        val displayTemplate = if (preview == null) template.copy(
            styledNote = template.styledNote.ifBlank { "Check before handover" },
            businessCardName = template.businessCardName.ifBlank { "Reese Lopez" },
            businessCardRole = template.businessCardRole.ifBlank { "Site lead" },
            weather = template.weather.ifBlank { "Cloudy · 24 °C" },
            recordedAddress = source.recordedAddress,
        ) else template.copy(recordedAddress = source.recordedAddress)
        stampDetails(
            project = source.project,
            note = source.note,
            time = source.time,
            offset = source.offset,
            location = source.location,
            template = displayTemplate,
            photoCode = source.photoCode,
            logo = logo,
            headingDegrees = source.headingDegrees,
            map = map,
            editedTime = source.editedTime,
        )
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    val geometry = placement ?: remember { StampPreviewGeometry() }
    val activeTemplate by rememberUpdatedState(template)
    val move by rememberUpdatedState(onMove)
    val selectedGroup by rememberUpdatedState(movingGroup)
    val selectLayer by rememberUpdatedState(onSelectLayer)
    val resize by rememberUpdatedState(onResize)
    var dragGuide by remember { mutableStateOf<Offset?>(null) }
    val dragTarget = Modifier.testTag("stampDragCanvas").pointerInput(geometry) {
        awaitEachGesture {
            val first = awaitFirstDown()
            val target = selectedGroup ?: return@awaitEachGesture
            val hit = if (selectLayer != null) geometry.hitLayer(first.position) else null
            val bounds = geometry.groups[target]?.let(::RectF) ?: RectF()
            val frame = geometry.frame?.let(::RectF) ?: return@awaitEachGesture
            if (frame.isEmpty) return@awaitEachGesture
            val hitArea = RectF(bounds).apply { inset(-12.dp.toPx(), -12.dp.toPx()) }
            val canMove = !bounds.isEmpty && hitArea.contains(first.position.x, first.position.y) &&
                (target == StampGroup.WHOLE || hit == null || hit == StampGroup.WHOLE || hit == target)
            val start = geometry.offsets[target] ?: activeTemplate.offsetFor(target)
            val minX = minOf(0f, frame.left - bounds.left)
            val maxX = maxOf(0f, frame.right - bounds.right)
            val minY = minOf(0f, frame.top - bounds.top)
            val maxY = maxOf(0f, frame.bottom - bounds.bottom)
            val neighbors = if (target == StampGroup.WHOLE) listOf(frame) else {
                geometry.groups.filterKeys { it != target && it != StampGroup.WHOLE }.values.map(::RectF) + frame
            }
            var scale = activeTemplate.styleFor(target).scale
            var dragging = false
            var wasMultiTouch = false
            var canResize = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val primary = event.changes.firstOrNull { it.id == first.id } ?: break
                    if (event.changes.any { it.isConsumed }) break
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size >= 2) {
                        if (!wasMultiTouch) {
                            val center = pressed.fold(Offset.Zero) { sum, change -> sum + change.position } /
                                pressed.size.toFloat()
                            canResize = !bounds.isEmpty && hitArea.contains(center.x, center.y)
                        }
                        wasMultiTouch = true
                        if (canResize && resize != null) {
                            val zoom = event.calculateZoom()
                            if (zoom.isFinite() && zoom > 0f && zoom != 1f) {
                                scale = (scale * zoom).coerceIn(0.5f, 2f)
                                resize?.invoke(target, scale)
                            }
                            dragGuide = null
                            event.changes.forEach { it.consume() }
                        }
                    } else if (!primary.pressed) {
                        if (!dragging && !wasMultiTouch && hit != null &&
                            (primary.position - first.position).getDistance() < viewConfiguration.touchSlop
                        ) selectLayer?.invoke(hit)
                        break
                    } else if (canMove && !wasMultiTouch) {
                        val delta = primary.position - first.position
                        if (dragging || delta.getDistance() > viewConfiguration.touchSlop) {
                            dragging = true
                            val x = delta.x.coerceIn(minX, maxX)
                            val y = delta.y.coerceIn(minY, maxY)
                            val candidate = RectF(bounds).apply { offset(x, y) }
                            val tolerance = 5.dp.toPx()
                            val snapX = nearestAlignment(candidate, neighbors, tolerance, horizontal = true)
                            val snapY = nearestAlignment(candidate, neighbors, tolerance, horizontal = false)
                            val alignedX = (x + (snapX?.delta ?: 0f)).coerceIn(minX, maxX)
                            val alignedY = (y + (snapY?.delta ?: 0f)).coerceIn(minY, maxY)
                            dragGuide = Offset(
                                snapX?.line ?: bounds.centerX() + alignedX,
                                snapY?.line ?: bounds.centerY() + alignedY,
                            )
                            move(target, StampOffset(start.x + alignedX / frame.width(), start.y + alignedY / frame.height()))
                            primary.consume()
                        }
                    }
                }
            } finally {
                dragGuide = null
            }
        }
    }
    Box(
        modifier.clip(shape).background(Color(0xff263024)),
        contentAlignment = Alignment.Center,
    ) {
        if (template.preset == null && image == null) {
            FinchIcon(R.drawable.lucide_image, contentDescription = null, tint = Color(0xffd5dec7), modifier = Modifier.size(26.dp))
        } else {
            Canvas(
                Modifier.matchParentSize().then(if (movingGroup == null) Modifier else dragTarget).then(
                    if (compact) Modifier else Modifier.semantics {
                        contentDescription = when {
                            preview == null -> "Sample " + template.preset?.label.orEmpty() + " stamp"
                            template.preset == null -> "Capture without a stamp"
                            else -> "Capture with " + template.preset.label + " stamp"
                        }
                    },
                ),
            ) {
                val bounds = geometry.groups
                bounds.clear()
                geometry.offsets.clear()
                val onGroupBounds: ((StampGroup, RectF) -> Unit)? = movingGroup?.let {
                    { group, rect -> bounds[group] = RectF(rect) }
                }
                val onGroupOffset: ((StampGroup, StampOffset) -> Unit)? = movingGroup?.let {
                    { group, offset -> geometry.offsets[group] = offset }
                }
                if (image == null) {
                    val ink = Color(0xffaeb4a2).copy(alpha = 0.23f)
                    val inset = 9.dp.toPx()
                    val arm = 14.dp.toPx()
                    val stroke = 1.dp.toPx()
                    for (x in listOf(inset, size.width - inset)) {
                        for (y in listOf(inset, size.height - inset)) {
                            val dx = if (x == inset) arm else -arm
                            val dy = if (y == inset) arm else -arm
                            drawLine(ink, Offset(x, y), Offset(x + dx, y), stroke)
                            drawLine(ink, Offset(x, y), Offset(x, y + dy), stroke)
                        }
                    }
                    drawIntoCanvas {
                        val width = size.width.toInt()
                        val frameHeight = size.height.toInt()
                        val previewHeight = if (compact) {
                            minOf(width, (frameHeight * 1.6f).toInt()).coerceAtLeast(frameHeight)
                        } else frameHeight
                        val offset = if (template.position.bottom) (frameHeight - previewHeight).toFloat() else 0f
                        geometry.frame = RectF(0f, offset, size.width, previewHeight + offset)
                        it.nativeCanvas.withTranslation(y = offset) {
                            drawStamp(this, width, previewHeight, details, onGroupBounds, onGroupOffset)
                        }
                        for (rect in bounds.values) rect.offset(0f, offset)
                    }
                } else {
                    val widthScale = size.width / image.width
                    val heightScale = size.height / image.height
                    val scale = if (matchFrame) maxOf(widthScale, heightScale) else minOf(widthScale, heightScale)
                    val width = if (matchFrame) size.width else image.width * scale
                    val height = if (matchFrame) size.height else image.height * scale
                    val left = (size.width - width) / 2
                    val top = (size.height - height) / 2
                    geometry.frame = RectF(left, top, left + width, top + height)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.withTranslation(left, top) {
                            val insetX = (width - image.width * scale) / 2
                            val insetY = (height - image.height * scale) / 2
                            drawBitmap(image, null, RectF(insetX, insetY, width - insetX, height - insetY), paint)
                            drawStamp(this, width.toInt(), height.toInt(), details, onGroupBounds, onGroupOffset)
                        }
                    }
                    for (rect in bounds.values) rect.offset(left, top)
                }
                val selectedBounds = movingGroup?.let(bounds::get)
                dragGuide?.let { guide ->
                    geometry.frame?.let { imageFrame ->
                        val rulerInk = Color(0xffe1edac)
                        val shadow = Color(0xd9263024)
                        val top = Offset(guide.x, imageFrame.top)
                        val bottom = Offset(guide.x, imageFrame.bottom)
                        val left = Offset(imageFrame.left, guide.y)
                        val right = Offset(imageFrame.right, guide.y)
                        for ((start, end) in listOf(top to bottom, left to right)) {
                            drawLine(shadow, start, end, 3.dp.toPx())
                            drawLine(rulerInk, start, end, 1.dp.toPx())
                        }
                        for (mark in 1..9) {
                            val x = imageFrame.left + imageFrame.width() * mark / 10f
                            val y = imageFrame.top + imageFrame.height() * mark / 10f
                            val length = if (mark == 5) 8.dp.toPx() else 4.dp.toPx()
                            drawLine(rulerInk, Offset(x, imageFrame.top), Offset(x, imageFrame.top + length))
                            drawLine(rulerInk, Offset(imageFrame.left, y), Offset(imageFrame.left + length, y))
                        }
                    }
                }
                if (selectedBounds != null && !selectedBounds.isEmpty) {
                    val topLeft = Offset(selectedBounds.left, selectedBounds.top)
                    val outline = Size(selectedBounds.width(), selectedBounds.height())
                    val corner = CornerRadius(5.dp.toPx())
                    drawRoundRect(Color(0xcc16291a), topLeft, outline, corner, style = Stroke(3.dp.toPx()))
                    drawRoundRect(Color(0xffe1edac), topLeft, outline, corner, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
    }
}

private data class StampAlignment(val line: Float, val delta: Float)

private fun nearestAlignment(
    selected: RectF, neighbors: Collection<RectF>, tolerance: Float, horizontal: Boolean,
): StampAlignment? {
    fun RectF.anchors() = if (horizontal) listOf(left, centerX(), right) else listOf(top, centerY(), bottom)
    val edges = selected.anchors()
    var closest: StampAlignment? = null
    var distance = tolerance
    for (neighbor in neighbors) {
        for (anchor in neighbor.anchors()) {
            for (edge in edges) {
                val gap = kotlin.math.abs(edge - anchor)
                if (gap < distance) {
                    closest = StampAlignment(anchor, anchor - edge)
                    distance = gap
                }
            }
        }
    }
    return closest
}

internal class StampPreviewGeometry {
    var frame: RectF? = null
    val groups = mutableMapOf<StampGroup, RectF>()
    val offsets = mutableMapOf<StampGroup, StampOffset>()

    fun hitLayer(position: Offset): StampGroup? {
        if (groups[StampGroup.MAP]?.contains(position.x, position.y) == true) return StampGroup.MAP
        return groups.entries.toList().asReversed().firstOrNull { (group, bounds) ->
            group != StampGroup.WHOLE && bounds.contains(position.x, position.y)
        }?.key ?: StampGroup.WHOLE.takeIf {
            groups[it]?.contains(position.x, position.y) == true
        }
    }

    fun nudge(group: StampGroup, dx: Float, dy: Float): StampOffset? {
        val position = offsets[group] ?: return null
        val rect = groups[group] ?: return null
        val image = frame ?: return null
        val width = image.width()
        val height = image.height()
        if (width <= 0f || height <= 0f) return null
        val x = dx.coerceIn(minOf(0f, (image.left - rect.left) / width), maxOf(0f, (image.right - rect.right) / width))
        val y = dy.coerceIn(minOf(0f, (image.top - rect.top) / height), maxOf(0f, (image.bottom - rect.bottom) / height))
        if (x == 0f && y == 0f) return null
        return StampOffset((position.x + x).coerceIn(-1f, 1f), (position.y + y).coerceIn(-1f, 1f))
    }
}

@Composable
private fun StampDetailsEditor(
    template: StampTemplate,
    preview: StampPreview?,
    onChange: (StampTemplate) -> Unit,
    customDetails: @Composable () -> Unit,
) {
    var addingFields by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FinchText("Stamp fields", Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        FinchTextButton(onClick = { addingFields = !addingFields }, modifier = Modifier.testTag("stampAddField")) {
            FinchText(if (addingFields) "Done adding" else "Add field")
        }
    }
    customDetails()
    StudioHeading("Title")
    if (template.showTitle || addingFields) {
        StampToggle("Show title", template.showTitle, "stampShowTitle") { onChange(template.copy(showTitle = it)) }
    }
    if (template.showTitle) StampField("Heading", template.heading, "stampHeading") { onChange(template.copy(heading = it)) }
    if (template.projectVisible || addingFields) {
        StampToggle("Show project", template.projectVisible, "stampShowProject") { onChange(template.copy(showProject = it)) }
    }

    val hasPeople = (template.showCompany && template.organization.isNotBlank()) ||
        (template.showEmployeeName && template.worker.isNotBlank()) ||
        (template.showEmployeeNumber && template.employeeNumber.isNotBlank()) ||
        (template.showSite && template.site.isNotBlank()) || (template.showTags && template.tags.isNotBlank())
    if (addingFields || hasPeople) StudioDisclosure("People and place", "stampPeoplePlace") {
        if (addingFields || template.showCompany && template.organization.isNotBlank()) StampTextOption("Company", template.showCompany, template.organization, "stampCompany",
            onToggle = { onChange(template.copy(showCompany = it)) },
            onEdit = { onChange(template.copy(organization = it)) },
        )
        if (addingFields || template.showEmployeeName && template.worker.isNotBlank()) StampTextOption("Employee name", template.showEmployeeName, template.worker, "stampOperator",
            onToggle = { onChange(template.copy(showEmployeeName = it)) },
            onEdit = { onChange(template.copy(worker = it)) },
        )
        if (addingFields || template.showEmployeeNumber && template.employeeNumber.isNotBlank()) StampTextOption("Employee number", template.showEmployeeNumber, template.employeeNumber, "stampEmployeeNumber",
            onToggle = { onChange(template.copy(showEmployeeNumber = it)) },
            onEdit = { onChange(template.copy(employeeNumber = it)) },
        )
        if (addingFields || template.showSite && template.site.isNotBlank()) StampTextOption("Site", template.showSite, template.site, "stampSite",
            onToggle = { onChange(template.copy(showSite = it)) },
            onEdit = { onChange(template.copy(site = it)) },
        )
        if (addingFields || template.showTags && template.tags.isNotBlank()) StampTextOption("Tags", template.showTags, template.tags, "stampTags",
            onToggle = { onChange(template.copy(showTags = it)) },
            onEdit = { onChange(template.copy(tags = it)) },
        )
    }

    if (addingFields || template.showAddress) StudioDisclosure("Address", "stampAddressOptions") {
        StampToggle("Show address", template.showAddress, "stampShowAddress") {
            onChange(template.copy(showAddress = it))
        }
        if (template.showAddress) {
            FinchText("With Location on, Sitefinch fills the selected details.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AddressPart.entries.forEach { part ->
                StampToggle(part.label, part in template.addressParts, "stampAddress" + part.name) { checked ->
                    val selected = if (checked) template.addressParts + part else template.addressParts - part
                    onChange(template.copy(addressParts = selected))
                }
            }
            StampField("Manual address (optional)", template.address, "stampAddress", maxCharacters = 140) {
                onChange(template.copy(address = it))
            }
        }
    }

    if (addingFields || template.showTime || template.showNote || template.showCoordinates ||
        template.showPhotoCode || template.showMap || template.showAltitude || template.showCompass
    ) StudioDisclosure("Capture details", "stampCaptureFields") {
        if (addingFields || template.showTime) StampToggle("Device time", template.showTime, "stampShowTime") { onChange(template.copy(showTime = it)) }
        if (addingFields || template.showNote) StampToggle("Job note", template.showNote, "stampShowNote") { onChange(template.copy(showNote = it)) }
        if (addingFields || template.showCoordinates) StampToggle("Recorded coordinates", template.showCoordinates, "stampShowCoordinates") {
            onChange(template.copy(showCoordinates = it))
        }
        if (addingFields || template.showPhotoCode) StampToggle("Local photo code", template.showPhotoCode, "stampShowPhotoCode") {
            onChange(template.copy(showPhotoCode = it))
        }
        if (addingFields || template.showMap) StampToggle(
            "Map", template.showMap, "stampShowMap",
            detail = when {
                preview?.location != null -> "Uses the recorded position."
                else -> "Includes a map when a position is recorded."
            },
        ) { onChange(template.copy(showMap = it)) }
        if (template.showMap) {
            StampToggle(
                "Online street maps", template.onlineMap, "stampOnlineMap",
                detail = "OpenStreetMap receives requests for map tiles around your location. A regional map is available offline.",
            ) { onChange(template.copy(onlineMap = it)) }
        }
        if (addingFields || template.showAltitude) StampToggle(
            "Altitude", template.showAltitude, "stampShowAltitude",
            detail = if (preview?.location?.altitudeMeters != null) {
                "Uses the recorded altitude."
            } else {
                "Shown when the device records altitude."
            },
        ) { onChange(template.copy(showAltitude = it)) }
        if (addingFields || template.showCompass) StampToggle(
            "Compass", template.showCompass, "stampShowCompass",
            detail = if (preview?.headingDegrees != null) {
                "Uses the recorded heading."
            } else {
                "Shown when the device records a compass heading."
            },
        ) { onChange(template.copy(showCompass = it)) }
    }

    if (addingFields || template.showBusinessCard || template.showStyledNote || template.showWeather) {
        StudioDisclosure("Extra fields", "stampExtraFields") {
            if (addingFields || template.showBusinessCard) StampToggle("Business card", template.showBusinessCard, "stampShowBusinessCard") {
                onChange(template.copy(showBusinessCard = it))
            }
            if (template.showBusinessCard) {
                StampField("Name", template.businessCardName, "stampBusinessCardName") {
                    onChange(template.copy(businessCardName = it))
                }
                StampField("Role", template.businessCardRole, "stampBusinessCardRole") {
                    onChange(template.copy(businessCardRole = it))
                }
                StampField("Contact", template.businessCardContact, "stampBusinessCardContact") {
                    onChange(template.copy(businessCardContact = it))
                }
            }
            if (addingFields || template.showStyledNote) StampToggle("Styled note", template.showStyledNote, "stampShowStyledNote") {
                onChange(template.copy(showStyledNote = it))
            }
            if (template.showStyledNote) {
                StampField("Note text", template.styledNote, "stampStyledNote", maxCharacters = 160) {
                    onChange(template.copy(styledNote = it))
                }
                ChoiceChips(
                    StampNoteStyle.entries, template.styledNoteStyle, StampNoteStyle::label, { "stampNoteStyle" + it.name },
                ) { onChange(template.copy(styledNoteStyle = it)) }
            }
            if (addingFields || template.showWeather) StampToggle(
                "Weather", template.showWeather, "stampShowWeather",
                detail = "Enter conditions to print on this stamp.",
            ) { onChange(template.copy(showWeather = it)) }
            if (template.showWeather) {
                StampField("Conditions", template.weather, "stampWeather") { onChange(template.copy(weather = it)) }
            }
        }
    }
}

@Composable
private fun StudioDisclosure(title: String, tag: String, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    FinchTextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        FinchText(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        FinchIcon(
            if (expanded) R.drawable.lucide_chevron_up else R.drawable.lucide_chevron_down,
            contentDescription = if (expanded) "Collapse" else "Expand",
        )
    }
    if (expanded) content()
}

@Composable
private fun StampTextOption(
    label: String,
    shown: Boolean,
    value: String,
    tag: String,
    onToggle: (Boolean) -> Unit,
    onEdit: (String) -> Unit,
) {
    StampToggle(label, shown, tag + "Visible", onChange = onToggle)
    if (shown) StampField(label, value, tag, onChange = onEdit)
}

@Composable
private fun StampLogoEditor(
    template: StampTemplate,
    logo: Bitmap?,
    importing: Boolean,
    logoError: Boolean,
    onPick: () -> Unit,
    onChange: (StampTemplate) -> Unit,
) {
    StudioHeading("Logo")
    StampToggle("Show logo", template.showLogo, "stampShowLogo") { onChange(template.copy(showLogo = it)) }
    if (logo != null) {
        val paint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
        Canvas(
            Modifier.size(88.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .semantics { contentDescription = "Logo crop preview" },
        ) {
            drawIntoCanvas {
                drawStampLogo(
                    it.nativeCanvas, logo, template.logoZoom, template.logoShape,
                    RectF(0f, 0f, size.width, size.height), paint,
                )
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FinchOutlineButton(
            onClick = onPick,
            enabled = !importing,
            modifier = Modifier.testTag("pickStampLogo"),
        ) {
            FinchIcon(R.drawable.lucide_image_plus, contentDescription = null, modifier = Modifier.size(18.dp))
            FinchText(if (template.logoId == null) "Choose image" else "Replace image", Modifier.padding(start = 8.dp))
        }
        if (template.logoId != null) {
            FinchTextButton(
                onClick = { onChange(template.copy(logoId = null, logoZoom = 1f)) },
                enabled = !importing,
            ) { FinchText("Remove logo") }
        }
    }
    if (importing) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FinchSpinner(Modifier.size(16.dp), strokeWidth = 2.dp)
            FinchText("Importing logo")
        }
    } else if (logoError) {
        FinchText("Couldn't open this image. Choose another image.", color = MaterialTheme.colorScheme.error)
    }
    if (logo != null) {
        StudioHeading("Logo shape")
        ChoiceChips(StampLogoShape.entries, template.logoShape, StampLogoShape::label, { "logoShape" + it.name }) {
            onChange(template.copy(logoShape = it))
        }
        StudioHeading("Logo position")
        ChoiceChips(StampLogoSide.entries, template.logoSide, StampLogoSide::label, { "logoSide" + it.name }) {
            onChange(template.copy(logoSide = it))
        }
        StudioHeading("Crop zoom")
        FinchSlider(
            value = template.logoZoom,
            onValueChange = { onChange(template.copy(logoZoom = it)) },
            valueRange = 1f..3f,
            modifier = Modifier.fillMaxWidth().testTag("logoCropZoom")
                .semantics { contentDescription = "Crop zoom" },
        )
        FinchTextButton(onClick = { onChange(template.copy(logoZoom = 1f)) }, enabled = template.logoZoom != 1f) {
            FinchText("Reset crop")
        }
    }
}

@Composable
internal fun StudioHeading(label: String) {
    FinchText(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun StampField(
    label: String,
    value: String,
    tag: String,
    maxCharacters: Int = 64,
    onChange: (String) -> Unit,
) {
    FinchTextField(
        value = value,
        onValueChange = { onChange(it.take(maxCharacters).dropLastWhile(Char::isHighSurrogate)) },
        label = label,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        singleLine = true,
    )
}

@Composable
internal fun StampToggle(
    label: String,
    checked: Boolean,
    tag: String,
    detail: String? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            FinchText(label)
            if (detail != null) {
                FinchText(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FinchSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun <T> ChoiceChips(
    values: List<T>,
    selected: T?,
    label: (T) -> String,
    tag: (T) -> String,
    swatch: ((T) -> Color)? = null,
    enabled: (T) -> Boolean = { true },
    onSelect: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (value in values) {
            FinchChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                enabled = enabled(value),
                label = { FinchText(label(value)) },
                leadingIcon = swatch?.let { color ->
                    {
                        Box(
                            Modifier.size(17.dp).background(Color(0xff495042), CircleShape).padding(2.dp)
                                .background(color(value), CircleShape),
                        )
                    }
                },
                modifier = Modifier.testTag(tag(value)),
            )
        }
    }
}
