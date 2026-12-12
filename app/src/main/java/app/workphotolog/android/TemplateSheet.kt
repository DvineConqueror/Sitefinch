package app.workphotolog.android

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit

private val templateSaver = Saver<StampTemplate, String>(
    save = { it.toJson() },
    restore = { StampTemplate.fromJson(it) },
)

internal enum class TemplateTab(val label: String, val tag: String) {
    PRESETS("Presets", "presetStyles"), FIELD_KITS("Field kits", "fieldKitStyles"),
    EXPLORE("Explore", "exploreStyles"), SAVED("Saved", "savedStyles"),
}

@Composable
fun StampTemplateSheet(
    template: StampTemplate,
    onApply: (StampTemplate) -> Unit,
    onDismiss: () -> Unit,
    library: Map<String, StampTemplate> = emptyMap(),
    onSaveTemplate: (String, StampTemplate) -> Unit = { _, _ -> },
    onDeleteTemplate: (String) -> Unit = {},
    preview: StampPreview? = null,
    startEditing: Boolean = false,
    libraryModel: WorkPhotoModel? = null,
    onCustomize: () -> Unit = {},
    captureFrameRatio: Float? = null,
    onPreviewFraming: () -> Unit = {},
) {
    val appliedTemplate = rememberSaveable(saver = templateSaver) { template }
    val appliedKit = remember(appliedTemplate) {
        fieldKitTemplates.firstOrNull { it.template == appliedTemplate }
    }
    val appliedSaved = remember(appliedTemplate) {
        library.entries.firstOrNull { it.value == appliedTemplate }?.key
    }
    var draft by rememberSaveable(stateSaver = templateSaver) { mutableStateOf(appliedTemplate) }
    var editing by rememberSaveable { mutableStateOf(startEditing && appliedTemplate.preset != null) }
    var tab by rememberSaveable {
        mutableStateOf(when {
            appliedSaved != null -> TemplateTab.SAVED
            appliedKit != null -> TemplateTab.FIELD_KITS
            else -> TemplateTab.PRESETS
        })
    }
    var category by rememberSaveable { mutableStateOf(ExploreCategory.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var activeName by rememberSaveable { mutableStateOf(appliedSaved) }
    var activePreset by rememberSaveable {
        mutableStateOf(appliedKit?.tag ?: (starterTemplates + exploreTemplates).firstOrNull { it.template == appliedTemplate }?.tag)
    }
    var saving by rememberSaveable { mutableStateOf(false) }
    var removeName by rememberSaveable { mutableStateOf<String?>(null) }
    var exportName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var previewExpanded by rememberSaveable { mutableStateOf(false) }
    var showingFraming by rememberSaveable { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val controlsPreferences = LocalContext.current.getSharedPreferences("camera", Context.MODE_PRIVATE)
    var controlsOnLeft by rememberSaveable { mutableStateOf(controlsPreferences.getBoolean("stamp_controls_left", false)) }
    val landscapeActions: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FinchTextButton(onClick = { saving = true }, modifier = Modifier.weight(0.9f).testTag("saveTemplateStyle")) {
                FinchText("Save style")
            }
            FinchButton(onClick = { onApply(draft) }, modifier = Modifier.weight(1.1f).testTag("applyTemplate")) {
                FinchText("Use for capture")
            }
        }
    }
    val framingRatio = captureFrameRatio?.takeIf { it.isFinite() && it > 0f }
    val hasSavedSelection = activeName?.let(library::containsKey) == true
    val showFraming = showingFraming && framingRatio != null && hasSavedSelection
    val requestClose = {
        if (draft == appliedTemplate) onDismiss() else confirmDiscard = true
    }

    Dialog(
        onDismissRequest = {
            when {
                showFraming -> showingFraming = false
                editing && previewExpanded -> previewExpanded = false
                editing -> editing = false
                else -> requestClose()
            }
        },
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        MatchDialogSystemBars()
        val inLibrary = !editing && tab == TemplateTab.SAVED
        Box(
            Modifier.fillMaxSize()
                .then(if (inLibrary || editing || showFraming) Modifier.background(MaterialTheme.colorScheme.surface) else Modifier)
                .safeDrawingPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (showFraming) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FinchIconButton(onClick = { showingFraming = false }) {
                            FinchIcon(R.drawable.lucide_arrow_left, "Back to saved templates")
                        }
                        FinchText("Current framing", Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        StudioPreviewFrame(
                            draft, Modifier.aspectRatio(checkNotNull(framingRatio)).testTag("currentFramingPreview"),
                            logo = rememberStampLogo(draft.logoId), preview = preview, matchFrame = true,
                        )
                    }
                    if (preview?.image == null) {
                        FinchText("Camera image unavailable. Showing stamp placement.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 8.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        FinchButton(onClick = { onApply(draft) }, modifier = Modifier.testTag("applyFramingTemplate")) {
                            FinchText("Use for capture")
                        }
                    }
                }
                return@Box
            }
            if (inLibrary) {
                SavedTemplateLibrary(
                    library, activeName, draft, query,
                    onQuery = { query = it.take(64) },
                    onTab = {
                        if (tab != it) query = ""
                        tab = it
                    },
                    onSelect = { name, style ->
                        activeName = name
                        activePreset = null
                        draft = style
                    },
                    onDelete = { removeName = it },
                    onExport = if (libraryModel != null) ({ exportName = it }) else null,
                    onCustomize = { onCustomize(); editing = true },
                    onApply = { onApply(draft) },
                    onClose = requestClose,
                    onCurrentFraming = if (framingRatio != null && hasSavedSelection) {
                        { onPreviewFraming(); showingFraming = true }
                    } else null,
                ) {
                    if (libraryModel != null) {
                        TemplateTransferPanel(
                            libraryModel, exportName,
                            onExportNameHandled = { exportName = null },
                            onImported = { query = "" },
                        )
                    }
                }
                return@Box
            }
            Column(
                Modifier.widthIn(max = if (editing && landscape) 1080.dp else 640.dp).fillMaxWidth()
                    .then(if (editing) Modifier.fillMaxHeight() else Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(top = 8.dp)
                    .testTag("stampSheet"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = if (editing) 12.dp else 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editing) {
                        FinchIconButton(onClick = { if (previewExpanded) previewExpanded = false else editing = false }) {
                            FinchIcon(R.drawable.lucide_arrow_left,
                                contentDescription = if (previewExpanded) "Back to editor" else "Back to templates")
                        }
                    }
                    FinchText(
                        if (editing && previewExpanded) "Stamp preview" else if (editing) "Customize stamp" else "Templates",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    FinchIconButton(onClick = requestClose) {
                        FinchIcon(R.drawable.lucide_x, contentDescription = "Close templates")
                    }
                }

                val body = Modifier.weight(1f, fill = false)
                if (editing) {
                    StampStudioEditor(
                        draft, { draft = it }, Modifier.weight(1f), preview,
                        expanded = previewExpanded, onExpand = { previewExpanded = it },
                        onTransform = { transform -> draft = transform(draft) },
                        landscape = landscape,
                        controlsOnLeft = controlsOnLeft,
                        onChangeControlSide = {
                            controlsOnLeft = !controlsOnLeft
                            controlsPreferences.edit { putBoolean("stamp_controls_left", controlsOnLeft) }
                        },
                        landscapeActions = landscapeActions,
                    )
                } else {
                    FinchTabs(
                        items = TemplateTab.entries,
                        active = tab,
                        label = TemplateTab::label,
                        modifierFor = { Modifier.testTag(it.tag) },
                        onSelect = { destination ->
                            if (tab != destination) query = ""
                            tab = destination
                        },
                    )
                    Column(
                        modifier = body.testTag("templateCatalogScroll").verticalScroll(rememberScrollState()).fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FinchTextField(
                            value = query,
                            onValueChange = { query = it.take(64) },
                            label = "Search templates",
                            leadingIcon = { FinchIcon(R.drawable.lucide_search, contentDescription = null) },
                            trailingIcon = if (query.isNotEmpty()) ({
                                FinchIconButton(onClick = { query = "" }) {
                                    FinchIcon(R.drawable.lucide_x, contentDescription = "Clear search")
                                }
                            }) else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("searchTemplates"),
                        )
                        if (tab == TemplateTab.FIELD_KITS) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TemplateCategories(category) { category = it }
                            }
                        } else if (tab == TemplateTab.EXPLORE) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TemplateCategories(category) { category = it }
                            }
                        }
                        val catalog = when (tab) {
                            TemplateTab.EXPLORE -> exploreTemplates
                            TemplateTab.FIELD_KITS -> fieldKitTemplates
                            else -> starterTemplates
                        }
                        val options = catalog.filter { option ->
                            val matchesCategory = tab == TemplateTab.PRESETS ||
                                category == ExploreCategory.ALL || option.category == category
                            matchesCategory && option.matches(query)
                        }
                        if (options.isEmpty()) {
                            FinchText("No styles match your search.", modifier = Modifier.padding(vertical = 12.dp))
                        }
                        TemplateGrid(options, draft, activePreset) { starter ->
                            activeName = null
                            if (activePreset != starter.tag) draft = starter.template
                            activePreset = starter.tag
                        }
                    }
                }

                if (editing && landscape) return@Column
                FinchRule(Modifier.padding(top = 8.dp))
                if (!editing) {
                    FinchText(
                        activeName ?: draft.displayName ?: "Clean photo",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(
                        start = 20.dp, end = 20.dp, top = if (editing) 12.dp else 0.dp, bottom = 12.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editing) {
                        FinchTonalButton(
                            onClick = { saving = true },
                            modifier = Modifier.weight(1f).testTag("saveTemplateStyle"),
                        ) { FinchText("Save to library") }
                    } else {
                        FinchTonalButton(
                            onClick = { onCustomize(); editing = true },
                            enabled = draft.preset != null,
                            modifier = Modifier.weight(1f).testTag("editTemplate"),
                        ) {
                            FinchIcon(R.drawable.lucide_sliders_horizontal, contentDescription = null, modifier = Modifier.size(18.dp))
                            FinchText("Customize", Modifier.padding(start = 6.dp))
                        }
                    }
                    FinchButton(onClick = { onApply(draft) }, modifier = Modifier.weight(1f).testTag("applyTemplate")) {
                        FinchText("Use for capture")
                    }
                }
            }
        }
    }
    if (confirmDiscard && tab == TemplateTab.SAVED && !editing) {
        LibraryPrompt(
            title = "Discard stamp changes?",
            onDismiss = { confirmDiscard = false },
            confirm = { FinchDangerButton(onDismiss) { FinchText("Discard changes") } },
            secondary = { LibraryAction("Keep editing", { confirmDiscard = false }, outlined = false) },
        ) {
            LibraryText("Your changes haven’t been applied.")
        }
    } else if (confirmDiscard) {
        FinchDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { FinchText("Discard stamp changes?") },
            text = { FinchText("Your changes haven’t been applied.") },
            confirmButton = {
                FinchDangerButton(onClick = onDismiss) {
                    FinchText("Discard changes")
                }
            },
            dismissButton = {
                FinchTextButton(onClick = { confirmDiscard = false }) { FinchText("Keep editing") }
            },
        )
    }
    if (saving) {
        SaveStyleDialog(activeName.orEmpty(), library.keys, onDismiss = { saving = false }) { name ->
            onSaveTemplate(name, draft)
            activeName = name
            saving = false
        }
    }
    removeName?.let { name ->
        LibraryPrompt(
            title = "Delete this style?",
            onDismiss = { removeName = null },
            confirm = {
                FinchDangerButton(onClick = {
                    onDeleteTemplate(name)
                    if (activeName == name) activeName = null
                    removeName = null
                }) { FinchText("Delete style") }
            },
            secondary = { LibraryAction("Cancel", { removeName = null }, outlined = false) },
        ) {
            LibraryText("$name will be removed from Saved templates.")
        }
    }
}

@Composable
private fun TemplateCategories(category: ExploreCategory, onSelect: (ExploreCategory) -> Unit) {
    for (filter in ExploreCategory.entries) {
        FinchChip(
            selected = category == filter,
            onClick = { onSelect(filter) },
            label = { FinchText(filter.label) },
            modifier = Modifier.testTag("exploreCategory" + filter.name),
        )
    }
}

@Composable
private fun TemplateGrid(
    options: List<StarterTemplate>,
    draft: StampTemplate,
    activePreset: String?,
    onSelect: (StarterTemplate) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth < 290.dp || fontScale >= 1.4f) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { option ->
                        val isSelected = activePreset == option.tag
                        TemplateCard(
                            option.title, if (isSelected) draft else option.template, isSelected,
                            option.tag, Modifier.weight(1f), option.description, option.sampleSubject,
                        ) { onSelect(option) }
                    }
                    if (columns == 2 && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TemplateCard(
    name: String,
    template: StampTemplate,
    selected: Boolean,
    tag: String,
    modifier: Modifier,
    description: String? = null,
    sampleSubject: String? = null,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surface)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .testTag(tag)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val logo = rememberStampLogo(template.logoId)
        StudioPreviewFrame(
            template, Modifier.fillMaxWidth().heightIn(min = 88.dp), compact = true,
            logo = logo, sampleSubject = sampleSubject,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FinchText(
                name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            )
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (selected) FinchIcon(R.drawable.lucide_check, contentDescription = null, tint = colors.onPrimaryContainer)
            }
        }
        if (description != null) {
            FinchText(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SaveStyleDialog(
    initialName: String,
    names: Set<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    val existing = names.firstOrNull { it.equals(name.trim(), ignoreCase = true) }
    FinchDialog(
        onDismissRequest = onDismiss,
        title = { FinchText("Save style") },
        text = {
            FinchTextField(
                value = name,
                onValueChange = { name = it.take(48).dropLastWhile(Char::isHighSurrogate) },
                label = "Style name",
                supportingText = if (existing != null) ({ FinchText("Replaces the saved style with this name.") }) else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("styleName"),
            )
        },
        confirmButton = {
            FinchButton(onClick = { onSave(existing ?: name.trim()) }, enabled = name.isNotBlank()) {
                FinchText(if (existing == null) "Save" else "Replace")
            }
        },
        dismissButton = { FinchTextButton(onClick = onDismiss) { FinchText("Cancel") } },
    )
}
