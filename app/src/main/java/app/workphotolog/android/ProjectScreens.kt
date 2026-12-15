package app.workphotolog.android

import android.media.MediaMetadataRetriever
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext

@Composable
fun ProjectsScreen(model: WorkPhotoModel, projects: List<Project>) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val selected = model.project?.id

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FinchText(
                if (model.draft != null) "Choose where to save" else "Choose a capture project",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FinchTonalButton(onClick = { creating = !creating }, enabled = !model.busy) {
                if (!creating) FinchIcon(R.drawable.lucide_plus, contentDescription = null, modifier = Modifier.size(20.dp))
                FinchText(if (creating) "Cancel" else "New project", Modifier.padding(start = if (creating) 0.dp else 6.dp))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (creating) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                    FinchTextField(
                        value = name,
                        onValueChange = { name = it.take(64) },
                        label = "Project name",
                        enabled = !model.busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("newProjectName"),
                    )
                    FinchButton(
                        onClick = { model.createProject(name.trim()) },
                        enabled = name.isNotBlank() && !model.busy,
                    ) { FinchText("Create project") }
                }
            }
            if (projects.isEmpty()) item {
                if (model.projectsFailed) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        FinchText("Couldn't open local storage. Check that this device has free space.")
                        FinchTextButton(onClick = model::retryStorage) { FinchText("Retry storage") }
                    }
                } else {
                    FinchText(
                        "Opening local storage",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            if (projects.isNotEmpty()) item {
                FinchText(
                    if (projects.size == 1) "1 project on this device" else "${projects.size} projects on this device",
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(projects, key = { it.id }) { project ->
                FinchRule()
                FinchListItem(
                    headlineContent = { FinchText(project.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = if (project.id == selected) ({ FinchText("Selected for capture") }) else null,
                    leadingContent = {
                        FinchIcon(
                            if (project.id == selected) R.drawable.lucide_check else R.drawable.lucide_folder_open,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = if (model.draft == null) ({
                        FinchIconButton(onClick = { model.openAlbum(project) }, enabled = !model.busy) {
                            FinchIcon(R.drawable.lucide_images, contentDescription = "Open ${project.name} album")
                        }
                    }) else null,
                    containerColor = if (project.id == selected) {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    } else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable(enabled = !model.busy) { model.selectProject(project) },
                )
            }
        }
    }
}

@Composable
fun ReviewScreen(model: WorkPhotoModel, draft: CaptureDraft, project: Project?) {
    val configured = remember(draft.stampJson) { StampTemplate.fromJson(draft.stampJson) }
    var previewStamp by rememberSaveable(draft.file.absolutePath) { mutableStateOf(configured.preset != null) }
    var stampLocation by rememberSaveable(draft.file.absolutePath) { mutableStateOf(configured.usesRecordedLocation) }
    var editStamp by rememberSaveable { mutableStateOf(false) }
    val template = if (configured.preset == null) StampTemplate.DEFAULT_COPY else configured
    val map = rememberStampMap(
        previewStamp && stampLocation && template.showMap, draft.location, template.mapZoom, template.onlineMap,
    )
    val stamp = stampDetails(
        project?.name ?: "Project", draft.note, draft.takenAtMillis, draft.utcOffsetMinutes,
        draft.location.takeIf { stampLocation }, template,
        logo = rememberStampLogo(template.logoId.takeIf { template.showLogo }),
        headingDegrees = draft.headingDegrees,
        map = map.takeIf { stampLocation },
    )
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val mediaSize = Modifier.fillMaxWidth().heightIn(max = 440.dp).aspectRatio(4f / 3f)
            if (draft.isVideo) {
                ClipPreview(draft.file, mediaSize)
            } else {
                PhotoImage(
                    draft.file, "Photo awaiting review", mediaSize,
                    if (previewStamp) stamp else null,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    FinchText("Project", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FinchText(project?.name ?: "Choose a project", style = MaterialTheme.typography.titleMedium)
                }
                FinchTextButton(onClick = model::openProjects, enabled = !model.busy) { FinchText("Change") }
            }
            FinchText("Device time · " + displayTime(draft.takenAtMillis, draft.utcOffsetMinutes), style = MaterialTheme.typography.bodyMedium)
            FinchText(
                draft.location?.let { displayLocation(it) } ?: "No location recorded",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FinchTextField(
                value = draft.note,
                onValueChange = model::setDraftNote,
                enabled = !model.busy,
                label = "Job note (optional)",
                minLines = 2,
                maxLines = 4,
                supportingText = { FinchText(draft.note.length.toString() + "/500 characters") },
                modifier = Modifier.fillMaxWidth(),
            )
            FinchRule()
            if (draft.isVideo) {
                FinchText(
                    configured.displayName?.let { "Recorded with $it stamp" } ?: "Clean clip",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FinchText(
                        configured.displayName ?: "Clean photo",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FinchTextButton(onClick = { editStamp = true }, enabled = !model.busy) { FinchText("Templates") }
                }
                ToggleRow(
                    "Preview job stamp",
                    "Sitefinch keeps the clean original and saves the selected stamp to Gallery.",
                    previewStamp,
                    { previewStamp = it },
                )
                if (previewStamp && draft.location != null && template.usesRecordedLocation) {
                    ToggleRow("Show recorded location in preview", null, stampLocation, { stampLocation = it })
                }
            }
        }
        FinchButton(
            onClick = model::save,
            enabled = !model.busy && project != null,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("saveOriginal"),
        ) {
            FinchText(when {
                model.busy -> "Saving"
                draft.isVideo -> "Save clip"
                else -> "Save original"
            })
        }
    }
    if (editStamp) {
        val image = rememberStampBackdrop(draft.file)
        StampTemplateSheet(
            configured,
            onApply = {
                model.applyDraftStamp(it)
                previewStamp = it.preset != null
                stampLocation = it.usesRecordedLocation
                editStamp = false
            },
            onDismiss = { editStamp = false },
            library = model.stampLibrary,
            onSaveTemplate = model::saveStamp,
            onDeleteTemplate = model::deleteStamp,
            libraryModel = model,
            preview = StampPreview(
                image, project?.name ?: "Project", draft.note, draft.takenAtMillis, draft.utcOffsetMinutes, draft.location,
                headingDegrees = draft.headingDegrees,
                recordedAddress = configured.recordedAddress,
            ),
        )
    }
}

@Composable
fun AlbumScreen(model: WorkPhotoModel, project: Project) {
    var attempt by remember(project.id) { mutableIntStateOf(0) }
    var loadingFailed by remember(project.id) { mutableStateOf(false) }
    val flow = remember(model, project.id, attempt) {
        model.repository.photos(project.id).catch {
            loadingFailed = true
            emit(emptyList())
        }
    }
    val loaded: List<Photo>? by flow.collectAsStateWithLifecycle(initialValue = null)
    val photos = loaded.orEmpty()
    val photoCount = photos.count { !it.isVideo }
    val clipCount = photos.size - photoCount
    var showShare by rememberSaveable(project.id) { mutableStateOf(false) }
    var includeLocation by rememberSaveable(project.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (photos.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val countLabel = buildList {
                add("$photoCount " + if (photoCount == 1) "photo" else "photos")
                if (clipCount > 0) add("$clipCount " + if (clipCount == 1) "clip" else "clips")
            }.joinToString(" · ")
            FinchText(countLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            FinchTonalButton(
                onClick = {
                    includeLocation = false
                    showShare = true
                },
                enabled = photoCount > 0 && !model.busy,
            ) {
                FinchIcon(R.drawable.lucide_share_2, contentDescription = null, modifier = Modifier.size(20.dp))
                FinchText(if (model.busy) "Preparing ZIP" else "Export ZIP", Modifier.padding(start = 6.dp))
            }
        }
        if (photos.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    FinchIcon(
                        R.drawable.lucide_image, contentDescription = null,
                        modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary,
                    )
                    if (loadingFailed) {
                        FinchText("Couldn't open this album", style = MaterialTheme.typography.titleMedium)
                        FinchButton(onClick = {
                            loadingFailed = false
                            attempt++
                        }) { FinchText("Retry album") }
                    } else if (loaded == null) {
                        FinchSpinner(Modifier.size(24.dp))
                        FinchText("Opening album", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        FinchText("No captures in this project", style = MaterialTheme.typography.titleMedium)
                        FinchText("Photos and clips appear here after you capture them.", style = MaterialTheme.typography.bodyMedium)
                        FinchButton(onClick = model::openCamera, enabled = !model.busy) { FinchText("Open camera") }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("albumGallery"),
                contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(photos.withGalleryCopies(model.galleryEdits), key = { it.id }) { entry ->
                    val photo = entry.photo
                    val edits = model.galleryEdits[photo.id]
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable(
                            enabled = !model.busy, role = Role.Button,
                            onClickLabel = if (photo.isVideo) "Open clip" else "View full screen",
                            onClick = { if (photo.isVideo) model.showPhoto(photo) else model.openGallery(photo, entry.copy?.id) },
                        ),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        val thumb = Modifier.fillMaxWidth().aspectRatio(1f)
                        if (photo.isVideo) MediaThumbnail(model.repository.originalFile(photo), true, thumb)
                        else PhotoImage(model.repository.originalFile(photo), null, thumb,
                            stamp = galleryStampDetails(photo, project.name, entry.stamp(edits)), reduceSize = true)
                        entry.copy?.let {
                            FinchText(it.label, style = MaterialTheme.typography.labelMedium)
                        }
                        FinchText(photo.note.ifBlank { if (photo.isVideo) "Work clip" else "Work photo" },
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FinchText(displayTime(photo.takenAtMillis, photo.utcOffsetMinutes),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (showShare) {
        FinchDialog(
            onDismissRequest = { showShare = false },
            title = { FinchText("Export project ZIP") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FinchText("Shares $photoCount original JPEGs with device times, job notes, photo IDs, and file hashes.")
                    if (clipCount > 0) FinchText("Share videos individually from the album.")
                    if (photos.any { !it.isVideo && it.location != null }) {
                        ToggleRow(
                            "Include recorded locations", "Adds coordinates, accuracy, and fix age.",
                            includeLocation, { includeLocation = it },
                        )
                    }
                }
            },
            confirmButton = {
                FinchButton(onClick = {
                    showShare = false
                    model.shareProject(project, includeLocation)
                }) { FinchText("Share ZIP") }
            },
            dismissButton = { FinchTextButton(onClick = { showShare = false }) { FinchText("Cancel") } },
        )
    }
}

@Composable
fun PhotoDetailsScreen(model: WorkPhotoModel, photo: Photo, project: Project?) {
    var includeLocation by rememberSaveable(photo.id) { mutableStateOf(false) }
    var showLocalCode by rememberSaveable(photo.id) { mutableStateOf(false) }
    var editStamp by rememberSaveable(photo.id) { mutableStateOf(false) }
    var editMarks by rememberSaveable(photo.id) { mutableStateOf(false) }
    var marks by remember(photo.id) { mutableStateOf(emptyList<PhotoMark>()) }
    val recordedTemplate = remember(photo.stampJson) { StampTemplate.fromJson(photo.stampJson) }
    var copyStampJson by rememberSaveable(photo.id) {
        mutableStateOf((if (recordedTemplate.preset == null) StampTemplate.DEFAULT_COPY else recordedTemplate).toJson())
    }
    var showStamp by rememberSaveable(photo.id) { mutableStateOf(!photo.isVideo && recordedTemplate.preset != null) }
    val template = remember(copyStampJson) { StampTemplate.fromJson(copyStampJson) }
    val projectName = project?.name ?: "Project"
    val logo = rememberStampLogo(template.logoId.takeIf { template.showLogo })
    val map = rememberStampMap(
        showStamp && includeLocation && template.showMap, photo.location, template.mapZoom, template.onlineMap,
    )
    val stamp = if (showStamp && template.preset != null) {
        stampDetails(
            projectName, photo.note, photo.takenAtMillis, photo.utcOffsetMinutes,
            photo.location.takeIf { includeLocation }, template,
            photoCode = photo.id.takeIf { showLocalCode }, logo = logo,
            headingDegrees = photo.headingDegrees,
            map = map.takeIf { includeLocation },
        )
    } else null
    val file = model.repository.originalFile(photo)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val mediaSize = Modifier.fillMaxWidth().heightIn(max = 440.dp).aspectRatio(4f / 3f)
        if (photo.isVideo) {
            ClipPreview(file, mediaSize)
            FinchText(recordedTemplate.displayName?.let { "Recorded with $it stamp" } ?: "Clean clip")
        } else {
            PhotoImage(
                file, if (stamp != null || marks.isNotEmpty()) "Photo copy preview" else "Original work photo",
                mediaSize, stamp, marks = marks,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinchOutlineButton(onClick = { editStamp = true }, enabled = !model.busy, modifier = Modifier.weight(1f)) {
                    FinchText("Edit stamp")
                }
                FinchOutlineButton(onClick = { editMarks = true }, enabled = !model.busy, modifier = Modifier.weight(1f)) {
                    FinchText("Markup")
                }
            }
        }
        FinchText(projectName, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        FinchText("Device time · " + displayTime(photo.takenAtMillis, photo.utcOffsetMinutes))
        photo.location?.let { FinchText(displayLocation(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (photo.note.isNotBlank()) FinchText(photo.note)
        FinchRule()
        ToggleRow(
            if (photo.isVideo) "Show clip ID" else "Show local photo code",
            if (stamp != null && template.showPhotoCode) "Also shows the code on the stamped copy." else null,
            showLocalCode, { showLocalCode = it },
        )
        if (showLocalCode) FinchText(photo.id, style = MaterialTheme.typography.bodyMedium)
        FinchOutlineButton(onClick = { model.checkIntegrity(photo) }, enabled = !model.busy) { FinchText("Check original file") }
        model.integrityResult?.let { matches ->
            FinchText(
                if (matches) "Original matches its saved SHA-256 hash." else "This file differs from its saved SHA-256 hash.",
                color = if (matches) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }

        FinchRule()
        FinchText(if (photo.isVideo) "Sharing" else "Share photo", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        FinchButton(onClick = { model.shareOriginal(photo) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
            FinchIcon(R.drawable.lucide_share_2, contentDescription = null, modifier = Modifier.size(18.dp))
            FinchText(if (photo.isVideo) "Share clip" else "Share original", Modifier.padding(start = 8.dp))
        }
        if (!photo.isVideo) {
            if (model.photoInGallery) {
                FinchText("Photo saved to Gallery", style = MaterialTheme.typography.bodyMedium)
            } else {
                FinchOutlineButton(
                    onClick = { model.savePhotoToGallery(photo, projectName) },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { FinchText("Save photo to Gallery") }
            }
            if (template.preset != null) ToggleRow("Include stamp on copy", null, showStamp, { showStamp = it })
            if (stamp != null && photo.location != null && template.usesRecordedLocation) {
                ToggleRow("Include recorded location on copy", null, includeLocation, { includeLocation = it })
            }
            if (stamp != null || marks.isNotEmpty()) {
                FinchOutlineButton(
                    onClick = { model.sharePhotoCopy(photo, stamp, marks) },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { FinchText(if (marks.isEmpty()) "Share stamped copy" else "Share marked-up copy") }
            }
        }
        if (model.busy) FinchSpinner(Modifier.size(28.dp).align(Alignment.CenterHorizontally))
    }
    if (editStamp) {
        val image = rememberStampBackdrop(file)
        StampTemplateSheet(
            if (showStamp) template else StampTemplate(),
            onApply = {
                copyStampJson = it.copy(recordedAddress = recordedTemplate.recordedAddress).toJson()
                showStamp = it.preset != null
                editStamp = false
            },
            onDismiss = { editStamp = false },
            library = model.stampLibrary,
            onSaveTemplate = model::saveStamp,
            onDeleteTemplate = model::deleteStamp,
            libraryModel = model,
            preview = StampPreview(
                image, projectName, photo.note, photo.takenAtMillis, photo.utcOffsetMinutes, photo.location,
                photoCode = photo.id.takeIf { showLocalCode },
                headingDegrees = photo.headingDegrees,
                recordedAddress = recordedTemplate.recordedAddress,
            ),
        )
    }
    if (editMarks) {
        PhotoMarkupEditor(file, stamp, marks, onApply = {
            marks = it
            editMarks = false
        }, onDismiss = { editMarks = false })
    }
}

@Composable
private fun rememberStampBackdrop(file: File): android.graphics.Bitmap? {
    val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            try {
                decodeJpeg(file, 660)
            } catch (_: java.io.IOException) {
                null
            }
        }
    }
    return bitmap
}

@Composable
internal fun rememberStampLogo(id: String?): android.graphics.Bitmap? {
    val context = LocalContext.current
    val logo by produceState<Pair<String?, android.graphics.Bitmap?>>(null to null, id) {
        value = id to StampLogoStore(context).loadLogo(id)
    }
    return logo.second.takeIf { logo.first == id }
}

internal val StampTemplate.usesRecordedLocation: Boolean
    get() = showCoordinates || showMap || showAltitude || (showAddress && recordedAddress.isNotEmpty())

@Composable
internal fun rememberStampMap(enabled: Boolean, fix: LocationFix?, zoom: Float, online: Boolean): android.graphics.Bitmap? {
    if (!enabled || fix == null) return null
    val context = LocalContext.current
    val map by produceState<Pair<Pair<LocationFix, Boolean>, android.graphics.Bitmap?>?>(null, fix, zoom, online) {
        value = (fix to online) to renderStampMap(context, fix, zoom, online)
    }
    return map?.takeIf { it.first == (fix to online) }?.second
}

@Composable
internal fun MediaThumbnail(file: File, video: Boolean, modifier: Modifier) {
    if (!video) {
        PhotoImage(file, null, modifier, reduceSize = true)
        return
    }
    val frame by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(file.absolutePath)
                reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 200, 200)?.asImageBitmap()
            } catch (_: RuntimeException) {
                null
            } finally {
                reader.release()
            }
        }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center) {
        frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        FinchIcon(
            R.drawable.lucide_circle_play, null, Modifier.size(20.dp),
            tint = if (frame != null) Color.White else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ClipPreview(file: File, modifier: Modifier) {
    var failed by remember(file) { mutableStateOf(false) }
    var playing by remember(file) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center) {
        if (failed) {
            FinchText("Video preview unavailable")
        } else if (playing) {
            AndroidView(
                factory = { context ->
                    VideoView(context).apply {
                        contentDescription = "Work clip player"
                        val controller = MediaController(context)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener {
                            start()
                            controller.show()
                        }
                        setOnCompletionListener {
                            controller.hide()
                            playing = false
                        }
                        setOnErrorListener { _, _, _ ->
                            controller.hide()
                            failed = true
                            true
                        }
                        setVideoPath(file.absolutePath)
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.stopPlayback() },
            )
        } else {
            MediaThumbnail(file, true, Modifier.fillMaxSize())
            FinchButton(onClick = { playing = true }) { FinchText("Play clip") }
        }
    }
}

private fun displayLocation(location: LocationFix): String =
    location.precision.replaceFirstChar(Char::uppercase) + " location · " + displayPosition(location)

@Composable
internal fun ToggleRow(title: String, detail: String?, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(value = enabled, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            FinchText(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                FinchText(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FinchSwitch(checked = enabled, onCheckedChange = null)
    }
}

private data class PhotoPreview(val image: ImageBitmap? = null, val unavailable: Boolean = false)

@Composable
internal fun PhotoImage(
    file: File,
    description: String?,
    modifier: Modifier,
    stamp: StampDetails? = null,
    reduceSize: Boolean = false,
    marks: List<PhotoMark> = emptyList(),
    inspection: Boolean = false,
) {
    val preview by produceState(PhotoPreview(), file, stamp, reduceSize, marks, inspection) {
        value = PhotoPreview()
        if (stamp != null) delay(140)
        value = withContext(Dispatchers.IO) {
            try {
                val maxEdge = when {
                    reduceSize -> 320
                    inspection -> 2400
                    else -> 1400
                }
                val bitmap = decodeJpeg(file, maxEdge, mutable = stamp != null || marks.isNotEmpty())
                if (stamp != null) drawStamp(bitmap, stamp)
                if (marks.isNotEmpty()) drawPhotoMarks(android.graphics.Canvas(bitmap), bitmap.width, bitmap.height, marks)
                PhotoPreview(bitmap.asImageBitmap())
            } catch (_: java.io.IOException) {
                PhotoPreview(unavailable = true)
            } catch (_: IllegalArgumentException) {
                PhotoPreview(unavailable = true)
            }
        }
    }
    Box(
        modifier.then(if (inspection) Modifier else Modifier.clip(RoundedCornerShape(if (reduceSize) 10.dp else 16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)),
        contentAlignment = Alignment.Center,
    ) {
        val image = preview.image
        if (image != null) {
            if (inspection) GalleryImage(image, description)
            else Image(image, description, Modifier.fillMaxSize(),
                contentScale = if (reduceSize && stamp == null) ContentScale.Crop else ContentScale.Fit)
        } else if (preview.unavailable) {
            if (!reduceSize) FinchText("Photo preview unavailable")
            else FinchIcon(R.drawable.lucide_image, contentDescription = null)
        } else {
            FinchSpinner(Modifier.size(if (reduceSize) 18.dp else 30.dp))
        }
    }
}
