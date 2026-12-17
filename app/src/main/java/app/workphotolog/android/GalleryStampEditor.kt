package app.workphotolog.android

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.json.JSONObject
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GalleryStampEditor(model: WorkPhotoModel, photo: Photo, project: String, before: GalleryStamp, onClose: () -> Unit) {
    val capture = remember(photo) { photo.captureStamp() }
    var draftJson by rememberSaveable(photo.id) { mutableStateOf(before.toJson().toString()) }
    var history by rememberSaveable(photo.id) { mutableStateOf(arrayListOf<String>()) }
    var grouping by remember { mutableStateOf(false) }
    var checkpointed by remember { mutableStateOf(false) }
    fun update(transform: (GalleryStamp) -> GalleryStamp) {
        val current = GalleryStamp.read(JSONObject(draftJson))
        val next = transform(current)
        if (next == current) {
            return
        }
        if (!grouping || !checkpointed) {
            history = ArrayList(history).apply { add(draftJson) }
            checkpointed = grouping
        }
        draftJson = next.toJson().toString()
    }
    var editingNote by rememberSaveable { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) }
    val draft = remember(draftJson) { GalleryStamp.read(JSONObject(draftJson)) }
    val template = draft.template
    val includeLocation = draft.includeLocation
    val note = draft.note
    val context = LocalContext.current
    val exportDetails = galleryStampDetails(photo, project, draft)
    var exporting by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf(false) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(before.template.preset == null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmSave by rememberSaveable { mutableStateOf(false) }
    var keep by rememberSaveable { mutableStateOf(false) }
    var keepStamped by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val file = remember(photo.id) { model.repository.originalFile(photo) }
    val image by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            try { decodeJpeg(file, 1200) } catch (_: java.io.IOException) { null } catch (_: IllegalArgumentException) { null }
        }
    }
    val preview = StampPreview(image, project, note ?: photo.note, draft.editedTime ?: photo.takenAtMillis, photo.utcOffsetMinutes,
        location = photo.location.takeIf { includeLocation },
        photoCode = photo.id.takeIf { template.showPhotoCode }, headingDegrees = photo.headingDegrees,
        recordedAddress = template.recordedAddress.takeIf { includeLocation }.orEmpty(),
        editedTime = draft.editedTime != null)
    fun close() {
        if (saving || exporting) return
        if (draft == before) onClose() else confirmDiscard = true
    }
    Dialog(onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MatchDialogSystemBars()
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FinchIconButton(onClick = ::close) { FinchIcon(R.drawable.lucide_x, "Close stamp editor") }
                FinchText("Edit photo stamp", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                FinchOutlineButton(onClick = { comparing = !comparing }) {
                    FinchText(if (comparing) "After" else "Before")
                }
                FinchIconButton(onClick = { showTools = !showTools }) {
                    FinchIcon(R.drawable.lucide_ellipsis, "Stamp options")
                }
            }
            if (showTools) {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    FinchTextButton(onClick = { showTools = false; picking = true }) { FinchText("Templates") }
                    if (template.preset != null) FinchTextButton(onClick = { showTools = false; editingNote = true }) {
                        FinchText("Edit job note")
                    }
                    if (exportDetails != null) FinchTextButton(enabled = !exporting, onClick = {
                        exporting = true
                        exportError = false
                        scope.launch {
                            try {
                                val png = withContext(Dispatchers.IO) {
                                    val map = exportDetails.map ?: if (template.showMap && includeLocation) {
                                        renderStampMap(context, photo.location, template.mapZoom, template.onlineMap)
                                    } else null
                                    createStampPng(context, file, exportDetails.copy(map = map))
                                }
                                context.shareFile(ShareRequest(png, "image/png"))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                exportError = true
                            } finally {
                                exporting = false
                            }
                        }
                    }) { FinchText(if (exporting) "Exporting…" else "Export stamp PNG") }
                    FinchTextButton(enabled = draft != capture, onClick = {
                        update { capture }
                        comparing = false
                        showTools = false
                    }) { FinchText("Reset to capture") }
                    if (template.preset != null && photo.location != null) FinchChip(
                        includeLocation, { update { it.copy(includeLocation = !it.includeLocation) } }, { FinchText("Recorded location") },
                    )
                }
                FinchRule()
            }
            if (exportError) FinchText("Couldn't export stamp PNG. Try again.", Modifier.padding(horizontal = 16.dp))
            if (comparing || template.preset == null) {
                val shown = if (comparing) before else draft
                PhotoImage(file, if (comparing) "Before preview" else "After preview",
                    Modifier.weight(1f).fillMaxWidth(), stamp = galleryStampDetails(photo, project, shown), inspection = true)
            } else {
                StampStudioEditor(
                    template, { next -> update { it.copy(template = next) } },
                    Modifier.weight(1f).pointerInput(photo.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            grouping = true
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                } while (event.changes.any { it.pressed })
                            } finally {
                                grouping = false
                                checkpointed = false
                            }
                        }
                    },
                    preview,
                    expanded = expanded, onExpand = { expanded = it },
                    onTransform = { transform -> update { it.copy(template = transform(it.template)) } },
                    sampleMap = false, showPlacementHint = true,
                    customDetails = {
                        FinchText(if (draft.editedTime == null) "Recorded time" else "Edited time",
                            style = MaterialTheme.typography.titleSmall)
                        FinchText(displayTime(preview.time, preview.offset))
                        FlowRow {
                            FinchTextButton(onClick = {
                                val offset = ZoneOffset.ofTotalSeconds(photo.utcOffsetMinutes * 60)
                                val shown = Instant.ofEpochMilli(preview.time).atOffset(offset)
                                DatePickerDialog(context, { _, year, month, day ->
                                    val date = LocalDate.of(year, month + 1, day)
                                    TimePickerDialog(context, { _, hour, minute ->
                                        val edited = date.atTime(hour, minute).toInstant(offset).toEpochMilli()
                                        update { it.copy(editedTime = edited, template = it.template.copy(showTime = true)) }
                                    }, shown.hour, shown.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                                }, shown.year, shown.monthValue - 1, shown.dayOfMonth).show()
                            }) { FinchText("Edit date and time") }
                            if (draft.editedTime != null) FinchTextButton(onClick = {
                                update { it.copy(editedTime = null) }
                            }) { FinchText("Use recorded time") }
                        }
                    },
                )
            }
            FinchRule()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FinchTextButton(onClick = {
                    if (history.isNotEmpty()) {
                        history = ArrayList(history).apply { draftJson = removeAt(lastIndex) }
                    }
                    comparing = false
                }, modifier = Modifier.weight(1f), enabled = history.isNotEmpty()) {
                    FinchText("Undo")
                }
                FinchButton(onClick = { confirmSave = true }, enabled = draft != before,
                    modifier = Modifier.testTag("saveGalleryStamp")) { FinchText("Save edits") }
            }
        }
    }
    if (editingNote) {
        var value by rememberSaveable { mutableStateOf(note ?: photo.note) }
        FinchDialog(onDismissRequest = { editingNote = false }, title = { FinchText("Edit stamp job note") },
            text = { FinchTextField(value, { value = it.take(500) }, label = "Job note") },
            confirmButton = { FinchButton(onClick = {
                update { it.copy(note = value.trim().dropLastWhile(Char::isHighSurrogate).takeUnless { it == photo.note }) }
                editingNote = false
            }) { FinchText("Apply note") } },
            dismissButton = { FinchTextButton(onClick = { editingNote = false }) { FinchText("Cancel") } })
    }
    if (picking) FinchDialog(
        onDismissRequest = { picking = false },
        title = { FinchText("Choose a stamp") },
        text = {
            Column {
                (model.stampLibrary.toList() + starterTemplates.map { it.title to it.template })
                    .filter { it.second.preset != null }.forEach { (name, style) ->
                        FinchTextButton(onClick = {
                            update { it.copy(template = style.copy(recordedAddress = capture.template.recordedAddress)) }
                            comparing = false
                            picking = false
                        }) { FinchText(name) }
                    }
            }
        },
        confirmButton = { FinchTextButton(onClick = { picking = false }) { FinchText("Close") } },
    )
    if (confirmDiscard) FinchDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { FinchText("Discard unsaved edits?") },
        text = { FinchText("Your saved photo version will stay as it is.") },
        confirmButton = { FinchDangerButton(onClick = onClose) { FinchText("Discard edits") } },
        dismissButton = { FinchTextButton(onClick = { confirmDiscard = false }) { FinchText("Keep editing") } },
    )
    if (confirmSave) FinchDialog(
        onDismissRequest = { if (!saving) confirmSave = false },
        title = { FinchText("Save photo edits") },
        text = {
            Column {
                ToggleRow("Keep a copy in this album", null, keep) { if (!saving) keep = it }
                if (keep && before.template.preset != null) {
                    FinchChip(!keepStamped, { keepStamped = false }, { FinchText("Original photo (no stamp)") }, enabled = !saving)
                    FinchChip(keepStamped, { keepStamped = true }, { FinchText("Photo with its previous stamp") }, enabled = !saving)
                }
                if (error) FinchText("Couldn't save edits. Your draft is still here.")
            }
        },
        confirmButton = {
            FinchButton(enabled = !saving, onClick = {
                saving = true
                error = false
                scope.launch {
                    try {
                        val copy = if (!keep) null else if (keepStamped) before else GalleryStamp(StampTemplate(), false)
                        model.saveGalleryStamp(photo, draft, copy)
                        onClose()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        saving = false
                    }
                }
            }) { FinchText(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { FinchTextButton(enabled = !saving, onClick = { confirmSave = false }) { FinchText("Cancel") } },
    )
}
