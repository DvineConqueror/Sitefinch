package app.workphotolog.android

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.composables.core.DragIndication
import com.composables.core.ModalBottomSheet
import com.composables.core.Scrim
import com.composables.core.Sheet
import com.composables.core.SheetDetent
import com.composables.core.rememberModalBottomSheetState
import com.composeunstyled.LocalModalWindow
import com.composeunstyled.SliderState
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledDropdownMenuPanel
import com.composeunstyled.UnstyledProgressBar
import com.composeunstyled.UnstyledProgressIndicator
import com.composeunstyled.UnstyledSlider
import com.composeunstyled.UnstyledTab
import com.composeunstyled.UnstyledTabGroup
import com.composeunstyled.UnstyledTabList
import com.composeunstyled.UnstyledToggleSwitch

private val ControlShape = RoundedCornerShape(10.dp)
private val PanelShape = RoundedCornerShape(16.dp)
private val ActionPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
internal fun FinchText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val overrides = TextStyle(color = color, fontWeight = fontWeight, fontSize = fontSize,
        textAlign = textAlign ?: TextAlign.Unspecified)
    val resolved = style.merge(overrides)
    BasicText(
        text, modifier, resolved.copy(color = when {
            resolved.color != Color.Unspecified -> resolved.color
            LocalContentColor.current != Color.Unspecified -> LocalContentColor.current
            else -> MaterialTheme.colorScheme.onSurface
        }),
        overflow = overflow, maxLines = maxLines,
    )
}

@Composable
internal fun FinchIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val ink = if (tint != Color.Unspecified) tint else MaterialTheme.colorScheme.onSurface
    Image(painterResource(icon), contentDescription, modifier.size(22.dp),
        colorFilter = ColorFilter.tint(ink))
}

private enum class ActionStyle { SOLID, TONAL, OUTLINE, PLAIN, DANGER, ICON, FILLED_ICON }

@Composable
private fun FinchAction(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    style: ActionStyle,
    contentPadding: PaddingValues,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val filled = style == ActionStyle.SOLID || style == ActionStyle.FILLED_ICON
    val iconOnly = style == ActionStyle.ICON || style == ActionStyle.FILLED_ICON
    val ink = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        filled -> colors.onPrimary
        style == ActionStyle.DANGER -> colors.error
        style == ActionStyle.PLAIN -> colors.primary
        style == ActionStyle.TONAL -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    val background = when {
        !enabled && filled -> colors.surfaceContainerHighest
        filled -> colors.primary
        style == ActionStyle.TONAL -> colors.primaryContainer
        style == ActionStyle.DANGER -> colors.errorContainer.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    UnstyledButton(
        onClick = onClick,
        modifier = if (iconOnly) modifier.size(48.dp) else modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = if (style == ActionStyle.FILLED_ICON) CircleShape else ControlShape,
        backgroundColor = background,
        borderColor = colors.outlineVariant,
        borderWidth = if (style == ActionStyle.OUTLINE) 1.dp else 0.dp,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink, LocalTextStyle provides MaterialTheme.typography.labelLarge) {
            content()
        }
    }
}

@Composable
internal fun FinchButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ActionPadding, content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.SOLID, contentPadding, content)

@Composable
internal fun FinchTonalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ActionPadding, content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.TONAL, contentPadding, content)

@Composable
internal fun FinchOutlineButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ActionPadding, content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.OUTLINE, contentPadding, content)

@Composable
internal fun FinchTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ActionPadding, content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.PLAIN, contentPadding, content)

@Composable
internal fun FinchDangerButton(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) =
    FinchAction(onClick, Modifier, true, ActionStyle.DANGER, ActionPadding, content)

@Composable
internal fun FinchIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.ICON, PaddingValues(0.dp), content)

@Composable
internal fun FinchFilledIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = FinchAction(onClick, modifier, enabled, ActionStyle.FILLED_ICON, PaddingValues(0.dp), content)

@Composable
internal fun FinchRule(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outlineVariant) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
internal fun FinchChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val ink = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    UnstyledButton(
        onClick = onClick, enabled = enabled, role = Role.RadioButton,
        modifier = modifier.heightIn(min = 48.dp).semantics { this.selected = selected },
        shape = ControlShape,
        contentPadding = PaddingValues(vertical = 5.dp),
    ) {
        Row(
            Modifier.heightIn(min = 36.dp)
                .background(if (selected) colors.primaryContainer else Color.Transparent, ControlShape)
                .border(1.dp, if (selected) colors.primary.copy(alpha = 0.38f) else colors.outlineVariant, ControlShape)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides ink, LocalTextStyle provides MaterialTheme.typography.labelLarge) {
                leadingIcon?.invoke()
                label()
            }
        }
    }
}

@Composable
internal fun <T : Enum<T>> FinchTabs(
    items: List<T>,
    active: T,
    label: (T) -> String,
    modifierFor: (T) -> Modifier,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    UnstyledTabGroup(selectedTab = active.name, tabs = items.map { it.name }) {
        UnstyledTabList(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { item ->
                val selected = item == active
                UnstyledTab(
                    key = item.name, selected = selected, onSelected = { onSelect(item) },
                    modifier = modifierFor(item).heightIn(min = 48.dp),
                    shape = ControlShape,
                    backgroundColor = if (selected) colors.primaryContainer else Color.Transparent,
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 12.dp),
                ) {
                    FinchText(label(item), color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun FinchMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    UnstyledDropdownMenuPanel(
        expanded = expanded, onDismissRequest = onDismissRequest, shape = PanelShape,
        modifier = Modifier.border(1.dp, colors.outlineVariant, PanelShape),
        backgroundColor = colors.surfaceContainer, contentPadding = PaddingValues(5.dp),
    ) { content() }
}

@Composable
internal fun FinchMenuItem(text: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier) {
    UnstyledButton(
        onClick = onClick, modifier = modifier.defaultMinSize(minWidth = 116.dp, minHeight = 48.dp),
        shape = ControlShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically,
    ) { text() }
}

@Composable
internal fun FinchTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    supportingText: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val ink = colors.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    BasicTextField(
        value = value, onValueChange = onValueChange,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        keyboardOptions = keyboardOptions, cursorBrush = SolidColor(colors.primary),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
        decorationBox = { input ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FinchText(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(colors.surfaceContainerLow, ControlShape)
                        .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outline, ControlShape)
                        .padding(start = 12.dp, end = if (trailingIcon == null) 12.dp else 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    leadingIcon?.invoke()
                    Box(Modifier.weight(1f).padding(vertical = 10.dp)) { input() }
                    trailingIcon?.invoke()
                }
                if (supportingText != null) {
                    CompositionLocalProvider(
                        LocalContentColor provides colors.onSurfaceVariant,
                        LocalTextStyle provides MaterialTheme.typography.bodySmall,
                    ) { supportingText() }
                }
            }
        },
    )
}

@Composable
internal fun FinchSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    UnstyledToggleSwitch(
        toggled = checked, onToggled = onCheckedChange,
        modifier = Modifier.size(width = 46.dp, height = 28.dp),
        shape = CircleShape,
        backgroundColor = if (checked) colors.primary else colors.surfaceContainerHighest,
        contentPadding = PaddingValues(4.dp),
    ) {
        Box(Modifier.size(20.dp).background(if (checked) colors.onPrimary else colors.onSurfaceVariant, CircleShape))
    }
}

@Composable
internal fun FinchSlider(
    value: Float, onValueChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val state = remember(valueRange) { SliderState(value, valueRange, 0) }
    val currentValue by rememberUpdatedState(value)
    val update by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) { state.value = value }
    LaunchedEffect(state) {
        snapshotFlow { state.value }.collect { if (it != currentValue) update(it) }
    }
    UnstyledSlider(
        state = state, modifier = modifier.fillMaxWidth().height(48.dp),
        track = {
            Box(Modifier.fillMaxWidth().height(5.dp).background(colors.surfaceContainerHighest, CircleShape)) {
                val fraction = ((state.value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
                    .coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth(fraction).height(5.dp).background(colors.primary, CircleShape))
            }
        },
        thumb = { Box(Modifier.size(22.dp).background(colors.primary, CircleShape)) },
    )
}

@Composable
internal fun FinchProgress(progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    UnstyledProgressIndicator(
        progress = progress().coerceIn(0f, 1f),
        modifier = modifier.height(5.dp),
        shape = CircleShape,
        backgroundColor = colors.surfaceContainerHighest,
    ) { UnstyledProgressBar(shape = CircleShape, color = colors.primary) }
}

@Composable
internal fun FinchSpinner(
    modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, strokeWidth: Dp = 3.dp,
) {
    val transition = rememberInfiniteTransition(label = "Loading")
    val angle by transition.animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "Loading arc",
    )
    UnstyledProgressIndicator(modifier = modifier.size(32.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val inset = Offset(stroke / 2f, stroke / 2f)
            val bounds = Size(size.width - stroke, size.height - stroke)
            drawArc(color.copy(alpha = 0.2f), 0f, 360f, false, inset, bounds, style = Stroke(stroke))
            drawArc(color, angle, 108f, false, inset, bounds, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
internal fun FinchListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).background(containerColor).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingContent?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleSmall) { headlineContent() }
            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.bodySmall,
                LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
            ) { supportingContent?.invoke() }
        }
        trailingContent?.invoke()
    }
}

@Composable
internal fun FinchDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismissRequest) {
        MatchDialogSystemBars()
        Column(
            Modifier.fillMaxWidth().background(colors.surface, PanelShape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.semantics { heading() }) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurface, LocalTextStyle provides MaterialTheme.typography.titleLarge) { title() }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) { text() }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

@Composable
internal fun FinchBanner(
    onClick: () -> Unit, enabled: Boolean, modifier: Modifier, shape: Shape,
    color: Color, contentColor: Color, content: @Composable () -> Unit,
) {
    UnstyledButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = shape, backgroundColor = color,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

@Composable
internal fun FinchSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState(initialDetent = SheetDetent.FullyExpanded)
    ModalBottomSheet(state = state, onDismiss = onDismiss) {
        MatchDialogSystemBars(LocalModalWindow.current)
        Scrim(scrimColor = Color.Black.copy(alpha = 0.48f))
        Sheet(
            modifier = Modifier.fillMaxWidth().statusBarsPadding(),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            backgroundColor = colors.surface,
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                    DragIndication(Modifier.width(34.dp).height(4.dp).background(colors.outline, CircleShape))
                }
                content()
            }
        }
    }
}
