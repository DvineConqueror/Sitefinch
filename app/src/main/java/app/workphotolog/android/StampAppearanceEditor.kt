package app.workphotolog.android

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun StampPlacementControls(
    template: StampTemplate,
    group: StampGroup,
    available: Set<StampGroup>,
    placement: StampPreviewGeometry,
    onSelect: (StampGroup) -> Unit,
    onChange: (StampTemplate) -> Unit,
    compact: Boolean = false,
    controlsOnLeft: Boolean = false,
    onChangeControlSide: () -> Unit = {},
) {
    val offset = template.offsetFor(group)
    val canReset = offset != template.defaultOffsetFor(group)
    val reset = { onChange(template.withOffset(group, template.defaultOffsetFor(group))) }
    if (compact) {
        var pickerOpen by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FinchOutlineButton(onClick = { pickerOpen = true }, modifier = Modifier.fillMaxWidth().testTag("stampThumbLayer")) {
                    FinchText(group.label, modifier = Modifier.weight(1f))
                    FinchIcon(R.drawable.lucide_chevron_down, contentDescription = "Choose layer")
                }
                FinchMenu(expanded = pickerOpen, onDismissRequest = { pickerOpen = false }) {
                    StampGroup.entries.filter { it in available }.forEach { layer ->
                        FinchMenuItem(
                            text = { FinchText(layer.label) },
                            onClick = { onSelect(layer); pickerOpen = false },
                            modifier = Modifier.testTag("stampDragGroup" + layer.name),
                        )
                    }
                    if (canReset) {
                        FinchRule()
                        FinchMenuItem(
                            text = { FinchText("Reset position") },
                            onClick = { reset(); pickerOpen = false },
                            modifier = Modifier.testTag("stampResetPosition"),
                        )
                    }
                }
            }
            val sideLabel = if (controlsOnLeft) "Move controls right" else "Move controls left"
            FinchIconButton(onClick = onChangeControlSide, modifier = Modifier.testTag("stampControlSide")) {
                FinchIcon(if (controlsOnLeft) R.drawable.lucide_chevron_right else R.drawable.lucide_chevron_left, sideLabel)
            }
        }
    } else {
        StudioHeading("Position on photo")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StampGroup.entries.filter { it in available }.forEach { layer ->
            FinchChip(
                selected = layer == group,
                onClick = { onSelect(layer) },
                label = { FinchText(layer.label) },
                modifier = Modifier.testTag("stampDragGroup" + layer.name),
            )
        }
        }
    }
    fun shift(x: Float, y: Float) {
        placement.nudge(group, x, y)?.let { onChange(template.withOffset(group, it)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FinchIconButton(onClick = { shift(-PLACEMENT_STEP, 0f) }, modifier = Modifier.testTag("stampMoveLeft")) {
            FinchIcon(R.drawable.lucide_chevron_left, contentDescription = "Move left")
        }
        FinchIconButton(onClick = { shift(0f, -PLACEMENT_STEP) }, modifier = Modifier.testTag("stampMoveUp")) {
            FinchIcon(R.drawable.lucide_arrow_up, contentDescription = "Move up")
        }
        FinchIconButton(onClick = { shift(0f, PLACEMENT_STEP) }, modifier = Modifier.testTag("stampMoveDown")) {
            FinchIcon(R.drawable.lucide_arrow_down, contentDescription = "Move down")
        }
        FinchIconButton(onClick = { shift(PLACEMENT_STEP, 0f) }, modifier = Modifier.testTag("stampMoveRight")) {
            FinchIcon(R.drawable.lucide_chevron_right, contentDescription = "Move right")
        }
        if (!compact) FinchTextButton(
            onClick = reset,
            enabled = canReset,
            modifier = Modifier.weight(1f).testTag("stampResetPosition"),
        ) { FinchText("Reset position") }
    }
}

private const val PLACEMENT_STEP = 0.025f

@Composable
internal fun StampAppearanceEditor(
    template: StampTemplate,
    logo: Bitmap?,
    onEditLogo: () -> Unit,
    onChange: (StampTemplate) -> Unit,
) {
    var pickingRole by rememberSaveable { mutableStateOf<PaletteRole?>(null) }

    FinchRule()
    StudioHeading("Layout")
    ChoiceChips(StampLayout.entries, template.layout, StampLayout::label, { "stampLayout" + it.name }) {
        onChange(template.copy(layout = it))
    }

    StudioHeading("Size")
    ChoiceChips(StampSize.entries, template.size, StampSize::label, { "stampSize" + it.name }) {
        onChange(template.copy(size = it))
    }

    StudioHeading("Stamp position")
    ChoiceChips(StampPosition.entries, template.position, StampPosition::label, { "stampPosition" + it.name }) {
        onChange(template.copy(position = it))
    }

    FinchRule()
    StudioHeading("Backdrop")
    ChoiceChips(StampBackground.entries, template.background, StampBackground::label, { "stampBackground" + it.name }) {
        onChange(template.copy(background = it))
    }
    val hasBackdrop = when (template.background) {
        StampBackground.NONE -> false
        StampBackground.PRESET -> template.layout != StampLayout.PLAIN
        StampBackground.SOLID -> true
    }
    if (hasBackdrop) {
        StampPercentSlider("Backdrop opacity", template.backgroundOpacity, 0f..1f, "stampBackgroundOpacity") {
            onChange(template.copy(backgroundOpacity = it))
        }
    }
    if (template.background == StampBackground.SOLID) {
        StampColorAction(PaletteRole.BACKDROP, template) { pickingRole = PaletteRole.BACKDROP }
    }

    FinchRule()
    StudioHeading("Typography")
    ChoiceChips(StampTypography.entries, template.typography, StampTypography::label, { "stampTypography" + it.name }) {
        onChange(template.copy(typography = it))
    }
    StampPercentSlider("Details text scale", template.textScale, 0.75f..1.5f, "stampTextScale") {
        onChange(template.copy(textScale = it))
    }
    StampToggle("Large clock", template.usesLargeClock, "stampLargeClock") { onChange(template.copy(largeClock = it)) }
    if (template.usesLargeClock) {
        StampPercentSlider("Clock scale", template.clockScale, 0.75f..1.6f, "stampClockScale") {
            onChange(template.copy(clockScale = it))
        }
    }

    FinchRule()
    val customAccent = template.accentColorArgb
    val customText = template.textColorArgb
    StudioHeading("Accent color")
    ChoiceChips(
        StampColor.entries, template.color.takeIf { customAccent == null }, StampColor::label, { "stampColor" + it.name },
        swatch = { Color(it.accent) },
    ) { onChange(template.copy(color = it, accentColorArgb = null)) }
    StampColorAction(PaletteRole.ACCENT, template) { pickingRole = PaletteRole.ACCENT }

    StudioHeading("Text color")
    ChoiceChips(
        StampTextColor.entries, template.textColor.takeIf { customText == null },
        StampTextColor::label, { "stampTextColor" + it.name }, swatch = { Color(it.argb) },
    ) { onChange(template.copy(textColor = it, textColorArgb = null)) }
    StampColorAction(PaletteRole.TEXT, template) { pickingRole = PaletteRole.TEXT }

    FinchRule()
    StampToggle("Show logo", template.showLogo, "stampStyleShowLogo") { onChange(template.copy(showLogo = it)) }
    FinchTextButton(onClick = onEditLogo, modifier = Modifier.testTag("stampStyleEditLogo")) { FinchText("Customize logo") }

    pickingRole?.let { role ->
        StampColorDialog(
            role = role,
            color = role.current(template),
            logo = logo,
            onDismiss = { pickingRole = null },
            onSelect = {
                onChange(role.apply(template, it))
                pickingRole = null
            },
        )
    }
}

@Composable
internal fun StampPercentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tag: String,
    onChange: (Float) -> Unit,
) {
    val percent = (value * 100).roundToInt().toString() + "%"
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FinchText(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            FinchText(percent, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FinchSlider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().testTag(tag).semantics {
                contentDescription = label
                stateDescription = percent
            },
        )
    }
}

private enum class PaletteRole(val label: String) {
    BACKDROP("Backdrop"), ACCENT("Accent"), TEXT("Text");

    fun current(template: StampTemplate): Int = when (this) {
        BACKDROP -> template.primaryColorArgb ?: template.color.background
        ACCENT -> template.accentColorArgb ?: template.color.accent
        TEXT -> template.textColorArgb ?: template.textColor.argb
    }

    fun apply(template: StampTemplate, argb: Int): StampTemplate = when (this) {
        BACKDROP -> template.copy(primaryColorArgb = argb)
        ACCENT -> template.copy(accentColorArgb = argb)
        TEXT -> template.copy(textColorArgb = argb)
    }
}

@Composable
private fun StampColorAction(role: PaletteRole, template: StampTemplate, onClick: () -> Unit) {
    val color = role.current(template)
    FinchTextButton(onClick = onClick, modifier = Modifier.testTag("stampPickColor" + role.name)) {
        PaletteSwatch(color)
        FinchText(role.label + " color · " + color.hex(), Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun StampColorDialog(
    role: PaletteRole,
    color: Int,
    logo: Bitmap?,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    var hex by rememberSaveable { mutableStateOf(color.hex()) }
    val selected = hex.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xff000000.toInt())
    val logoColors by produceState(emptyList<Int>(), logo) {
        value = withContext(Dispatchers.Default) { logo?.let(::sampleLogoColors).orEmpty() }
    }
    FinchDialog(
        onDismissRequest = onDismiss,
        title = { FinchText(role.label + " color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FinchTextField(
                    value = hex,
                    onValueChange = { text ->
                        val raw = text.removePrefix("#")
                        if (raw.length <= 6 && raw.all { it.digitToIntOrNull(16) != null }) {
                            hex = "#" + raw.uppercase(Locale.ROOT)
                        }
                    },
                    label = "Hex color",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stampHexColor"),
                )
                if (logoColors.isNotEmpty()) {
                    StudioHeading("From your logo")
                    ChoiceChips(
                        logoColors, selected, Int::hex, { "stampLogoColor" + it.hex() },
                        swatch = { Color(it) },
                    ) { hex = it.hex() }
                }
            }
        },
        confirmButton = {
            FinchButton(
                onClick = { selected?.let(onSelect) },
                enabled = selected != null,
                modifier = Modifier.testTag("stampUseColor"),
            ) { FinchText("Use color") }
        },
        dismissButton = { FinchTextButton(onClick = onDismiss) { FinchText("Cancel") } },
    )
}

@Composable
private fun PaletteSwatch(argb: Int) {
    Box(
        Modifier.size(18.dp).background(MaterialTheme.colorScheme.outline, CircleShape)
            .padding(2.dp).background(Color(argb), CircleShape),
    )
}

private fun Int.hex(): String = String.format(Locale.ROOT, "#%06X", this and 0xffffff)
