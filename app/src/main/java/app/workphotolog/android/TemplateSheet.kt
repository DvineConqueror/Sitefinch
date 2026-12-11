package app.workphotolog.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val templateSaver = Saver<StampTemplate, String>(
    save = { it.toJson() },
    restore = { StampTemplate.fromJson(it) },
)

private enum class TemplateTab(val label: String, val tag: String) {
    PRESETS("Presets", "presetStyles"), FIELD_KITS("Field kits", "fieldKitStyles"),
    EXPLORE("Explore", "exploreStyles"), SAVED("Saved", "savedStyles"),
}

@OptIn(ExperimentalMaterial3Api::class)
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
    var menuName by remember { mutableStateOf<String?>(null) }
    var exportName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val requestClose = {
        if (draft == appliedTemplate) onDismiss() else confirmDiscard = true
    }

    Dialog(
        onDismissRequest = { if (editing) editing = false else requestClose() },
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        MatchDialogSystemBars()
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(top = 8.dp)
                    .testTag("stampSheet"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = if (editing) 12.dp else 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editing) {
                        IconButton(onClick = { editing = false }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to templates")
                        }
                    }
                    Text(
                        if (editing) "Customize stamp" else "Templates",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    IconButton(onClick = requestClose) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close templates")
                    }
                }

                val body = Modifier.weight(1f, fill = false)
                if (editing) {
                    StampStudioEditor(draft, { draft = it }, body, preview)
                } else {
                    PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 12.dp) {
                        for (destination in TemplateTab.entries) {
                            Tab(
                                selected = tab == destination,
                                onClick = {
                                    if (tab != destination) query = ""
                                    tab = destination
                                },
                                text = { Text(destination.label, maxLines = 1) },
                                modifier = Modifier.testTag(destination.tag),
                            )
                        }
                    }
                    Column(
                        modifier = body.testTag("templateCatalogScroll").verticalScroll(rememberScrollState()).fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (tab == TemplateTab.SAVED && libraryModel != null) {
                            TemplateTransferPanel(
                                libraryModel,
                                exportName,
                                onExportNameHandled = { exportName = null },
                                onImported = { query = "" },
                            )
                        }
                        if (tab != TemplateTab.SAVED || library.isNotEmpty()) OutlinedTextField(
                            value = query,
                            onValueChange = { query = it.take(64) },
                            label = { Text(if (tab == TemplateTab.SAVED) "Search saved templates" else "Search templates") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (query.isNotEmpty()) ({
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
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
                        if (tab == TemplateTab.SAVED) {
                            val entries = library.entries.filter { it.key.contains(query.trim(), ignoreCase = true) }
                                .sortedBy { it.key.lowercase() }
                            if (entries.isEmpty()) {
                                Text(
                                    if (library.isEmpty()) "Save a style from Customize or import one from another device."
                                    else "No saved templates match your search.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((name, saved) in entries) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TemplateCard(
                                            name, saved, activeName == name, "savedStamp",
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            activeName = name
                                            activePreset = null
                                            draft = saved
                                        }
                                        Box {
                                            IconButton(onClick = { menuName = name }) {
                                                Icon(Icons.Outlined.MoreVert, contentDescription = "Options for $name")
                                            }
                                            DropdownMenu(expanded = menuName == name, onDismissRequest = { menuName = null }) {
                                                if (libraryModel != null) DropdownMenuItem(
                                                    text = { Text("Export template") },
                                                    leadingIcon = { Icon(Icons.Outlined.IosShare, null) },
                                                    onClick = {
                                                        menuName = null
                                                        exportName = name
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Delete style") },
                                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                                    onClick = {
                                                        menuName = null
                                                        removeName = name
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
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
                                Text("No styles match your search.", modifier = Modifier.padding(vertical = 12.dp))
                            }
                            TemplateGrid(options, draft, activePreset) { starter ->
                                activeName = null
                                if (activePreset != starter.tag) draft = starter.template
                                activePreset = starter.tag
                            }
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(top = 8.dp))
                if (!editing) {
                    Text(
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
                        FilledTonalButton(
                            onClick = { saving = true },
                            modifier = Modifier.weight(1f).testTag("saveTemplateStyle"),
                        ) { Text("Save style") }
                    } else {
                        FilledTonalButton(
                            onClick = { editing = true },
                            enabled = draft.preset != null,
                            modifier = Modifier.weight(1f).testTag("editTemplate"),
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Customize", Modifier.padding(start = 6.dp))
                        }
                    }
                    Button(onClick = { onApply(draft) }, modifier = Modifier.weight(1f).testTag("applyTemplate")) {
                        Text("Apply")
                    }
                }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard stamp changes?") },
            text = { Text("Your changes haven’t been applied.") },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text("Discard changes", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") }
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
        AlertDialog(
            onDismissRequest = { removeName = null },
            title = { Text("Delete this style?") },
            text = { Text(name + " will be removed from Saved styles.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteTemplate(name)
                    if (activeName == name) activeName = null
                    removeName = null
                }) { Text("Delete style") }
            },
            dismissButton = { TextButton(onClick = { removeName = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TemplateCategories(category: ExploreCategory, onSelect: (ExploreCategory) -> Unit) {
    for (filter in ExploreCategory.entries) {
        FilterChip(
            selected = category == filter,
            onClick = { onSelect(filter) },
            label = { Text(filter.label) },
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
            Text(
                name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            )
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.onPrimaryContainer)
            }
        }
        if (description != null) {
            Text(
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save style") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(48).dropLastWhile(Char::isHighSurrogate) },
                label = { Text("Style name") },
                supportingText = if (existing != null) ({ Text("Replaces the saved style with this name.") }) else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("styleName"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(existing ?: name.trim()) }, enabled = name.isNotBlank()) {
                Text(if (existing == null) "Save" else "Replace")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
