package app.workphotolog.android

import android.content.res.Configuration

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledDropdownMenu
import com.composeunstyled.UnstyledDropdownMenuPanel

@Composable
internal fun SavedTemplateLibrary(
    library: Map<String, StampTemplate>,
    selectedName: String?,
    draft: StampTemplate,
    query: String,
    onQuery: (String) -> Unit,
    onTab: (TemplateTab) -> Unit,
    onSelect: (String, StampTemplate) -> Unit,
    onDelete: (String) -> Unit,
    onExport: ((String) -> Unit)?,
    onCustomize: () -> Unit,
    onApply: () -> Unit,
    onClose: () -> Unit,
    onCurrentFraming: (() -> Unit)? = null,
    transfer: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val entries = remember(library, query) {
        library.entries.filter { it.key.contains(query.trim(), ignoreCase = true) }
            .sortedBy { it.key.lowercase() }
    }
    val resources = LocalContext.current.resources
    val sample = if (library.isEmpty()) null else remember(resources) {
        BitmapFactory.decodeResource(resources, R.drawable.saved_stamp_sample)
    }
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().testTag("stampSheet")) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryText(
                    "Saved templates",
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp,
                    ),
                )
                LibraryIconButton(R.drawable.lucide_x, "Close templates", onClose)
            }
            val categories: @Composable (Modifier) -> Unit = { area ->
                Row(
                    area.horizontalScroll(rememberScrollState()).selectableGroup()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (tab in TemplateTab.entries) {
                        val selected = tab == TemplateTab.SAVED
                        UnstyledButton(
                            onClick = { onTab(tab) },
                            role = Role.Tab,
                            modifier = Modifier.heightIn(min = 48.dp).testTag(tab.tag).semantics { this.selected = selected },
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            LibraryText(
                                tab.label,
                                color = if (selected) colors.primary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                modifier = if (selected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 9.dp, vertical = 4.dp) else Modifier,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            val fileActions: @Composable (Modifier) -> Unit = { area ->
                Column(
                    area.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) { transfer() }
            }
            if (landscape) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    categories(Modifier.weight(1f))
                    fileActions(Modifier.weight(0.9f))
                }
            } else {
                categories(Modifier.fillMaxWidth())
                fileActions(Modifier.fillMaxWidth())
            }
            LibraryRule()
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().selectableGroup().testTag("savedTemplateList"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (library.isNotEmpty()) item {
                    SavedTemplateSearch(query, onQuery)
                }
                if (entries.isEmpty()) item {
                    Column(Modifier.padding(vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryIcon(if (library.isEmpty()) R.drawable.lucide_layers else R.drawable.lucide_search, colors.primary)
                        LibraryText(
                            if (library.isEmpty()) "No saved templates yet" else "No matching templates",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        LibraryText(
                            if (library.isEmpty()) "Import a template file or save a style from Customize."
                            else "Try another name or clear your search.",
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                items(entries, key = { it.key }) { (name, style) ->
                    SavedTemplateCard(name, if (name == selectedName) draft else style, name == selectedName, sample,
                        onSelect = {
                            focus.clearFocus()
                            keyboard?.hide()
                            onSelect(name, style)
                        },
                        onExport = onExport?.let { { it(name) } },
                        onDelete = { onDelete(name) },
                    )
                }
            }
            LibraryRule()
            Column(Modifier.padding(horizontal = 20.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (!landscape && onCurrentFraming != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        LibraryText(
                            "Selected · " + (selectedName ?: draft.displayName ?: "Clean photo"),
                            Modifier.weight(1f), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1,
                        )
                        FinchTextButton(onClick = onCurrentFraming, modifier = Modifier.testTag("currentFraming")) {
                            FinchText("Current framing")
                        }
                    }
                } else if (!landscape) {
                    LibraryText("Selected · " + (selectedName ?: draft.displayName ?: "Clean photo"),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (landscape) {
                        LibraryText("Selected · " + (selectedName ?: draft.displayName ?: "Clean photo"),
                            Modifier.weight(1f), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                    if (landscape && onCurrentFraming != null) {
                        LibraryAction("Current framing", onCurrentFraming, Modifier.weight(1f).testTag("currentFraming"))
                    }
                    LibraryAction("Customize", onCustomize, Modifier.weight(1f).testTag("editTemplate"),
                        icon = R.drawable.lucide_sliders_horizontal, enabled = draft.preset != null)
                    LibraryAction("Use for capture", onApply, Modifier.weight(1f).testTag("applyTemplate"),
                        icon = R.drawable.lucide_check, primary = true)
                }
            }
        }
    }
}

@Composable
private fun SavedTemplateSearch(query: String, onQuery: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .testTag("searchTemplates").semantics { contentDescription = "Search saved templates" },
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.surfaceContainerLow, shape)
                    .border(1.dp, if (focused) colors.primary else colors.outlineVariant, shape)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryIcon(R.drawable.lucide_search, colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) LibraryText("Search saved templates", color = colors.onSurfaceVariant)
                    field()
                }
                if (query.isNotEmpty()) LibraryIconButton(R.drawable.lucide_x, "Clear search") { onQuery("") }
            }
        },
    )
}

@Composable
private fun SavedTemplateCard(
    name: String,
    style: StampTemplate,
    selected: Boolean,
    sample: Bitmap?,
    onSelect: () -> Unit,
    onExport: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clip(shape)
                .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                .selectable(selected, role = Role.RadioButton, onClick = onSelect)
                .testTag("savedStamp")
                .padding(horizontal = 10.dp).padding(top = 8.dp, bottom = 10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 3.dp, end = 50.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryText(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface)
                if (selected) LibraryIcon(R.drawable.lucide_check, colors.onPrimaryContainer)
            }
            val logo = rememberStampLogo(style.logoId)
            StudioPreviewFrame(style, Modifier.fillMaxWidth().aspectRatio(1.9f), logo = logo, sampleImage = sample)
            LibraryText("Sample", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 6.dp)) {
            UnstyledDropdownMenu(onExpandRequest = { expanded = true }) {
                LibraryIconButton(R.drawable.lucide_ellipsis, "Options for $name") { expanded = true }
                UnstyledDropdownMenuPanel(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.widthIn(min = 184.dp).border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp)),
                    shape = RoundedCornerShape(10.dp),
                    backgroundColor = colors.surfaceContainerHigh,
                    contentPadding = PaddingValues(5.dp),
                ) {
                    if (onExport != null) LibraryAction("Export template", {
                        expanded = false
                        onExport()
                    }, icon = R.drawable.lucide_upload, outlined = false)
                    LibraryAction("Delete style", {
                        expanded = false
                        onDelete()
                    }, icon = R.drawable.lucide_trash_2, outlined = false)
                }
            }
        }
    }
}

@Composable
internal fun LibraryAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    primary: Boolean = false,
    outlined: Boolean = true,
) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (icon != null) FinchIcon(icon, null, Modifier.size(19.dp))
        FinchText(label)
    }
    when {
        primary -> FinchButton(onClick, modifier, enabled, content = content)
        outlined -> FinchOutlineButton(onClick, modifier, enabled, content = content)
        else -> FinchTextButton(onClick, modifier, enabled, content = content)
    }
}

@Composable
private fun LibraryIconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    FinchIconButton(onClick) { FinchIcon(icon, description, Modifier.size(19.dp)) }
}

@Composable
internal fun LibraryText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    maxLines: Int = Int.MAX_VALUE,
) {
    FinchText(text, modifier, color, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun LibraryIcon(@DrawableRes icon: Int, color: Color) {
    FinchIcon(icon, null, Modifier.size(19.dp), color)
}

@Composable
private fun LibraryRule() {
    FinchRule()
}

@Composable
internal fun LibraryPrompt(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    FinchDialog(
        onDismissRequest = onDismiss,
        title = { FinchText(title) },
        text = content,
        confirmButton = confirm,
        dismissButton = secondary,
    )
}
