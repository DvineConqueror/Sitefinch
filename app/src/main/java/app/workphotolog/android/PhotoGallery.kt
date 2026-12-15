package app.workphotolog.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val GalleryMatte = Color(0xff111511)

@Composable
internal fun PhotoGallery(model: WorkPhotoModel, start: Photo, quick: QuickPhoto?, editorDark: Boolean) {
    val flow = remember(start.projectId) {
        model.repository.photos(start.projectId).catch { emit(emptyList()) }
    }
    val loaded: List<Photo>? by flow.collectAsStateWithLifecycle(initialValue = null)
    Dialog(
        onDismissRequest = model::closeGallery,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        MatchDialogSystemBars()
        val album = loaded
        if (album == null) {
            Box(Modifier.fillMaxSize().background(GalleryMatte), contentAlignment = Alignment.Center) { FinchSpinner() }
        } else {
            val photos = remember(album, start, model.galleryEdits) {
                val stills = album.filterNot { it.isVideo }
                (if (stills.any { it.id == start.id }) stills else listOf(start) + stills).withGalleryCopies(model.galleryEdits)
            }
            val pager = rememberPagerState(
                initialPage = photos.indexOfFirst { it.id == (model.galleryCopyId ?: start.id) }.coerceAtLeast(0),
                pageCount = { photos.size },
            )
            val scope = rememberCoroutineScope()
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val index = pager.currentPage.coerceIn(photos.indices)
            val entry = photos[index]
            val photo = entry.photo
            val project = model.project?.name ?: "Project"
            val stamp = entry.stamp(model.galleryEdits[photo.id])
            var original by rememberSaveable(entry.id) { mutableStateOf(false) }
            var editing by rememberSaveable(entry.id) { mutableStateOf(false) }
            var actions by rememberSaveable(entry.id) { mutableStateOf(false) }
            val displayed = if (original) GalleryStamp(StampTemplate(), false) else stamp
            val details = galleryStampDetails(photo, project, displayed)
            Column(Modifier.fillMaxSize().background(GalleryMatte).safeDrawingPadding().testTag("photoGallery")) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FinchIconButton(onClick = model::closeGallery) { FinchIcon(R.drawable.lucide_x, "Close photo viewer") }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        FinchText(photo.note.ifBlank { "Work photo" }, Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FinchText(when {
                            original || stamp.template.preset == null && entry.copy == null -> "Original"
                            entry.copy != null -> entry.copy.label
                            model.galleryEdits[photo.id] != null -> "Edited stamp"
                            else -> "Capture stamp"
                        },
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (entry.copy == null) FinchTonalButton(onClick = { editing = true }) {
                        FinchText(if (stamp.template.preset == null) "Add stamp" else "Edit")
                    }
                    FinchIconButton(onClick = { actions = !actions }) { FinchIcon(R.drawable.lucide_ellipsis, "Photo actions") }
                }
                if (actions) {
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        FinchTextButton(onClick = { original = !original }) {
                            FinchText(if (original) "View version" else "View original")
                        }
                        if (entry.copy != null) FinchTextButton(onClick = {
                            val source = photos.indexOfFirst { it.id == photo.id }
                            if (source >= 0) scope.launch { pager.animateScrollToPage(source) }
                        }) { FinchText("View source photo") }
                        FinchTextButton(onClick = {
                            if (details == null) model.shareOriginal(photo) else model.sharePhotoCopy(photo, details, emptyList())
                        }) { FinchText("Share") }
                        FinchTextButton(onClick = { model.publishGalleryVersion(photo, details) }) {
                            FinchText("Save to Android Gallery")
                        }
                    }
                }
                HorizontalPager(
                    state = pager, modifier = Modifier.weight(1f).fillMaxWidth().testTag("galleryPager"),
                    key = { photos[it].id },
                ) { page ->
                    val entry = photos[page]
                    val item = entry.photo
                    val edits = model.galleryEdits[item.id]
                    val version = if (original && page == index) GalleryStamp(StampTemplate(), false) else entry.stamp(edits)
                    val copy = quick?.file?.takeIf {
                        quick.photo.id == item.id && quick.stamped && entry.copy == null && edits == null &&
                            !(original && page == index) && it.isFile
                    }
                    PhotoImage(copy ?: model.repository.originalFile(item), item.note.ifBlank { "Work photo" },
                        Modifier.fillMaxSize(), stamp = if (copy == null) galleryStampDetails(item, project, version) else null,
                        inspection = true)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                ) {
                    FinchIconButton(onClick = { scope.launch { pager.animateScrollToPage(index - 1) } }, enabled = index > 0) {
                        FinchIcon(if (rtl) R.drawable.lucide_chevron_right else R.drawable.lucide_chevron_left, "Previous photo")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FinchText("${index + 1} of ${photos.size}", style = MaterialTheme.typography.labelLarge)
                        FinchText(displayTime(photo.takenAtMillis, photo.utcOffsetMinutes),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FinchIconButton(
                        onClick = { scope.launch { pager.animateScrollToPage(index + 1) } }, enabled = index < photos.lastIndex,
                    ) {
                        FinchIcon(if (rtl) R.drawable.lucide_chevron_left else R.drawable.lucide_chevron_right, "Next photo")
                    }
                }
                FinchTextButton(onClick = { model.openGalleryDetails(photo) },
                    modifier = Modifier.align(Alignment.CenterHorizontally)) { FinchText("Photo details") }
            }
            if (editing && entry.copy == null) key(photo.id) {
                WorkPhotoTheme(editorDark, model.palette) {
                    GalleryStampEditor(model, photo, project, stamp) {
                        editing = false
                        original = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun GalleryImage(image: ImageBitmap, description: String?) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var pan by remember(image) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    fun constrain(position: Offset, scale: Float): Offset {
        val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
        val x = ((image.width * fit * scale - viewport.width) / 2).coerceAtLeast(0f)
        val y = ((image.height * fit * scale - viewport.height) / 2).coerceAtLeast(0f)
        return Offset(position.x.coerceIn(-x, x), position.y.coerceIn(-y, y))
    }
    fun toggleZoom() {
        zoom = if (zoom > 1f) 1f else 2.5f
        pan = Offset.Zero
    }
    val transform = rememberTransformableState { scale, movement, _ ->
        zoom = (zoom * scale).coerceIn(1f, 4f)
        pan = constrain(pan + movement, zoom)
    }
    Box(
        Modifier.fillMaxSize().testTag("galleryImage").clipToBounds().onSizeChanged {
            viewport = it
            pan = constrain(pan, zoom)
        }.transformable(transform, canPan = { zoom > 1f })
            .pointerInput(image) { detectTapGestures(onDoubleTap = { toggleZoom() }) }
            .semantics {
                stateDescription = "${(zoom * 100).roundToInt()}% zoom"
                customActions = listOf(
                    CustomAccessibilityAction(if (zoom > 1f) "Reset zoom" else "Zoom in") { toggleZoom(); true },
                )
            },
    ) {
        Image(image, description, Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom
            scaleY = zoom
            translationX = pan.x
            translationY = pan.y
        }, contentScale = ContentScale.Fit)
    }
}
