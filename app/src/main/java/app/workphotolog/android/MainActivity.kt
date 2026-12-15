package app.workphotolog.android

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val model: WorkPhotoModel = viewModel()
            var frontFacing by rememberSaveable { mutableStateOf(false) }
            var frontOnlyCamera by remember { mutableStateOf(false) }
            val preferredDark = when (model.appearance) {
                AppAppearance.DEVICE -> isSystemInDarkTheme()
                AppAppearance.LIGHT -> false
                AppAppearance.DARK -> true
            }
            val dark = preferredDark || (model.page == Page.CAMERA && (frontFacing || frontOnlyCamera))
            SideEffect {
                val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            WorkPhotoTheme(dark, model.palette) {
                WorkPhotoApp(model, frontFacing, onChangeLens = { frontFacing = it },
                    onFrontOnlyCamera = { frontOnlyCamera = it }, preferredDark = preferredDark)
            }
        }
    }
}

@Composable
private fun WorkPhotoApp(
    model: WorkPhotoModel,
    frontFacing: Boolean,
    onChangeLens: (Boolean) -> Unit,
    onFrontOnlyCamera: (Boolean) -> Unit,
    preferredDark: Boolean,
) {
    val context = LocalContext.current
    val projects by model.projects.collectAsStateWithLifecycle()
    val currentProject = projects.firstOrNull { it.id == model.selectedProjectId } ?: projects.firstOrNull()
    var showPhotoSettings by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = model.page != Page.CAMERA || model.captureLocked) {
        if (model.page == Page.CAMERA) model.stopVideo() else model.back()
    }
    LaunchedEffect(model.notice) {
        val message = model.notice ?: return@LaunchedEffect
        delay(3_500)
        if (model.notice == message) model.clearNotice()
    }
    LaunchedEffect(model.shareRequest) {
        val share = model.shareRequest ?: return@LaunchedEffect
        model.clearShareRequest()
        try {
            context.shareFile(share)
        } catch (_: RuntimeException) {
            model.message("Couldn't open Android sharing.")
        }
    }

    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val title = when (model.page) {
            Page.CAMERA -> "Sitefinch"
            Page.REVIEW -> if (model.draft?.isVideo == true) "Review clip" else "Review photo"
            Page.PROJECTS -> "Projects"
            Page.ALBUM -> currentProject?.name ?: "Project photos"
            Page.PHOTO -> if (model.activePhoto?.isVideo == true) "Clip details" else "Photo details"
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.page == Page.CAMERA) {
                Image(
                    painterResource(R.drawable.sitefinch_mark), contentDescription = null,
                    modifier = Modifier.size(34.dp).background(Color(0xfff0e6ce), RoundedCornerShape(10.dp)),
                )
            } else {
                FinchIconButton(onClick = model::back, enabled = !model.busy) {
                    FinchIcon(R.drawable.lucide_arrow_left, contentDescription = "Back")
                }
            }
            FinchText(
                title, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (model.page == Page.CAMERA) {
                FinchIconButton(onClick = { showPhotoSettings = true }, enabled = !model.captureLocked) {
                    FinchIcon(R.drawable.lucide_settings, "Photo settings")
                }
            }
        }
        FinchRule()
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (model.page) {
                Page.CAMERA -> CameraPage(model, currentProject, frontFacing, onChangeLens, onFrontOnlyCamera)
                Page.REVIEW -> model.draft?.let { ReviewScreen(model, it, currentProject) }
                Page.PROJECTS -> ProjectsScreen(model, projects)
                Page.ALBUM -> currentProject?.let { AlbumScreen(model, it) }
                Page.PHOTO -> model.activePhoto?.let { PhotoDetailsScreen(model, it, currentProject) }
            }
            model.notice?.let { message ->
                FinchText(
                    message,
                    Modifier.align(Alignment.BottomCenter).padding(16.dp)
                        .background(colors.inverseSurface, RoundedCornerShape(10.dp)).padding(12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.inverseOnSurface,
                )
            }
        }
    }

    val galleryPhoto = model.galleryPhoto
    if (galleryPhoto != null) {
        WorkPhotoTheme(dark = true, model.palette) {
            PhotoGallery(model, galleryPhoto, model.quickPhoto?.takeIf { it.photo.projectId == galleryPhoto.projectId },
                editorDark = preferredDark)
        }
    } else model.quickPhoto?.let { capture ->
        QuickPhotoSheet(capture, model::shareQuickPhoto, model::openQuickPhotoDetails, model::dismissQuickPhoto,
            onView = { model.openGallery(capture.photo) })
    }
    SitefinchSettings(model, showPhotoSettings) { showPhotoSettings = false }

    if (model.showDiscard) {
        FinchDialog(
            onDismissRequest = model::dismissDiscard,
            title = { FinchText(if (model.draft?.isVideo == true) "Discard this clip?" else "Discard this photo?") },
            text = { FinchText("The capture and your review notes will be deleted.") },
            confirmButton = { FinchDangerButton(onClick = model::discard) { FinchText("Discard capture") } },
            dismissButton = { FinchTextButton(onClick = model::dismissDiscard) { FinchText("Keep reviewing") } },
        )
    }
}

@Composable
private fun CameraPage(
    model: WorkPhotoModel,
    project: Project?,
    frontFacing: Boolean,
    onChangeLens: (Boolean) -> Unit,
    onFrontOnlyCamera: (Boolean) -> Unit,
) {
    val activity = LocalActivity.current ?: return
    val lifecycle = LocalLifecycleOwner.current
    var cameraGranted by remember { mutableStateOf(activity.hasPermission(Manifest.permission.CAMERA)) }
    var locationGranted by remember { mutableStateOf(activity.hasLocationPermission()) }
    var deviceLocationEnabled by remember { mutableStateOf(activity.isDeviceLocationEnabled()) }
    var awaitingAppPermission by rememberSaveable { mutableStateOf(false) }
    var askedForCamera by rememberSaveable { mutableStateOf(false) }
    var askedForLocation by rememberSaveable { mutableStateOf(false) }
    var recordAudio by rememberSaveable { mutableStateOf(false) }
    var askedForAudio by rememberSaveable { mutableStateOf(false) }
    var session by remember { mutableStateOf<BoundCamera?>(null) }
    var showTemplates by rememberSaveable { mutableStateOf(false) }
    var showAddress by rememberSaveable { mutableStateOf(false) }
    var showNote by rememberSaveable { mutableStateOf(false) }
    var studioImage by remember { mutableStateOf<Bitmap?>(null) }
    var openStampEditor by rememberSaveable { mutableStateOf(false) }
    var photoRatio by rememberSaveable { mutableStateOf(PhotoRatio.FULL) }
    var torchOn by remember { mutableStateOf(false) }
    val status = model.recordingStatus
    val mode = model.captureMode
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (status != null) {
        DisposableEffect(activity) {
            val previousOrientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            onDispose { activity.requestedOrientation = previousOrientation }
        }
    }
    val canConfigure = !model.captureLocked
    val canZoom = canConfigure || (status != null && !model.recordingFinishing)
    val recentFlow = remember(project?.id) {
        project?.let { model.repository.recent(it.id).catch { emit(null) } } ?: flowOf(null)
    }
    val recent by recentFlow.collectAsStateWithLifecycle(initialValue = null)
    var bindFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val activeLocation = model.useLocation && locationGranted && deviceLocationEnabled
    val template = model.stampTemplate
    val stampUsesLocation = template.preset != null && (
        template.showCoordinates || template.showMap || template.showAltitude ||
            (template.showAddress && template.address.isBlank() && template.addressParts.isNotEmpty())
        )
    val lensFacing = session?.camera?.cameraInfo?.lensFacing
    val heading = rememberCaptureHeading(
        cameraGranted && (template.showCompass || showTemplates),
        frontFacing = lensFacing?.let { it == CameraSelector.LENS_FACING_FRONT } ?: frontFacing,
    )
    val needsAddress = activeLocation && (showTemplates || showAddress || (template.preset != null && template.showAddress))
    var locationRefresh by remember { mutableIntStateOf(0) }
    var locationTimedOut by remember { mutableStateOf(false) }
    val viewfinderSample by produceState<Pair<LocationFix, Long>?>(null, activeLocation, locationRefresh) {
        value = null
        locationTimedOut = false
        if (!activeLocation) return@produceState
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val timeout = launch {
                delay(12_000)
                if (value == null) locationTimedOut = true
            }
            var expiry: Job? = null
            try {
                locationFixes(activity).collect { fix ->
                    val now = SystemClock.elapsedRealtime()
                    val existing = value
                    if (fix.precision != "precise" && existing?.first?.precision == "precise" &&
                        now - existing.second + existing.first.ageMillis < MAX_LOCATION_AGE_MILLIS
                    ) return@collect
                    value = fix to now
                    locationTimedOut = false
                    expiry?.cancel()
                    expiry = launch {
                        delay(MAX_LOCATION_AGE_MILLIS - fix.ageMillis)
                        value = null
                        locationTimedOut = true
                    }
                }
                if (value == null) locationTimedOut = true
            } finally {
                timeout.cancel()
                expiry?.cancel()
                value = null
            }
        }
    }
    val previewFix = viewfinderSample?.first.takeIf { activeLocation }
    val missingStampLocation = stampUsesLocation && (!activeLocation || locationTimedOut)
    val addressFix = previewFix.takeIf { needsAddress }
    val addressSample by produceState<Pair<LocationFix, Map<AddressPart, String>>?>(
        null, addressFix?.latitude, addressFix?.longitude, addressFix?.precision,
    ) {
        val fix = addressFix ?: run {
            value = null
            return@produceState
        }
        do {
            val parts = resolveStampAddress(activity, fix)
            value = fix to parts
            if (parts.isNotEmpty()) break
            delay(5_000)
        } while (true)
    }
    val previewAddress = addressSample?.takeIf { (fix, _) ->
        addressFix != null && addressFix.latitude == fix.latitude && addressFix.longitude == fix.longitude &&
            addressFix.precision == fix.precision
    }?.second.orEmpty()
    fun openDeviceLocationSettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: android.content.ActivityNotFoundException) {
            model.message("Open Android Settings to turn on device location.")
        }
    }
    val previewMap = rememberStampMap(template.showMap, previewFix, template.mapZoom, template.onlineMap)
    val cameraRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraGranted = it
    }
    val locationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationGranted = activity.hasLocationPermission()
        model.setLocation(locationGranted)
        deviceLocationEnabled = activity.isDeviceLocationEnabled()
        if (locationGranted && !deviceLocationEnabled) openDeviceLocationSettings()
    }

    val audioRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        recordAudio = it
    }

    DisposableEffect(lifecycle, activity) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                deviceLocationEnabled = activity.isDeviceLocationEnabled()
            }
        }
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_EXPORTED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    cameraGranted = activity.hasPermission(Manifest.permission.CAMERA)
                    locationGranted = activity.hasLocationPermission()
                    deviceLocationEnabled = activity.isDeviceLocationEnabled()
                    locationRefresh++
                    if (awaitingAppPermission) {
                        awaitingAppPermission = false
                        if (locationGranted) {
                            model.setLocation(true)
                            if (!deviceLocationEnabled) openDeviceLocationSettings()
                        }
                    }
                    if (!activity.hasPermission(Manifest.permission.RECORD_AUDIO)) recordAudio = false
                }
                Lifecycle.Event.ON_STOP -> model.stopVideo()
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            activity.unregisterReceiver(receiver)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FinchTextButton(
                onClick = model::openProjects,
                enabled = canConfigure,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.weight(1f, fill = false).testTag("projectPicker"),
            ) {
                FinchIcon(R.drawable.lucide_folder_open, contentDescription = null, modifier = Modifier.size(20.dp))
                FinchText(
                    project?.name ?: "Choose project",
                    modifier = Modifier.padding(start = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val locationInk = if (missingStampLocation) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            FinchTextButton(
                onClick = { showAddress = true },
                enabled = canConfigure,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.testTag("captureLocationStatus")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                FinchIcon(
                    if (activeLocation) R.drawable.lucide_map_pin else R.drawable.lucide_map_pin_off,
                    null, Modifier.size(18.dp),
                    tint = if (canConfigure) locationInk else Color.Unspecified,
                )
                FinchText(
                    when {
                        missingStampLocation -> "Stamp missing location"
                        activeLocation && locationTimedOut -> "No location fix"
                        activeLocation && previewFix == null -> "Locating…"
                        activeLocation -> "Location on"
                        else -> "Location off"
                    },
                    Modifier.padding(start = 6.dp),
                    color = if (canConfigure) locationInk else Color.Unspecified,
                    maxLines = 1,
                )
            }
        }

        val viewfinder: @Composable (Modifier) -> Unit = { panel ->
            Box(
                modifier = panel.clip(RoundedCornerShape(20.dp))
                    .background(Color(0xff22281d))
                    .cameraPinchZoom(session?.camera, canZoom),
                contentAlignment = Alignment.Center,
            ) {
                if (cameraGranted && !bindFailed) {
                    val ratio = if (mode == CaptureMode.VIDEO) 16f / 9f
                        else photoRatio.landscapeRatio ?: (4f / 3f).takeIf { landscape }
                    val frame = if (ratio == null) Modifier.fillMaxSize()
                        else Modifier.aspectRatio(if (landscape) ratio else 1f / ratio)
                    key(photoRatio.takeIf { mode == CaptureMode.PHOTO }) {
                        CameraPreview(
                            retry, mode, frontFacing, frame,
                        onBound = { bound ->
                            session = bound
                            if (bound != null) {
                                onFrontOnlyCamera(!bound.canFlip &&
                                    bound.camera.cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT)
                            }
                        },
                            onError = {
                                session = null
                                bindFailed = true
                            },
                            onRecordingError = {
                                model.stopVideo()
                                model.message("Couldn't draw the video stamp.")
                            },
                        )
                    }
                    val bound = session
                    if (bound != null) {
                        if (status != null) {
                            model.recordingStamp?.let { CaptureStamp(it, frame) }
                        } else if (project != null && model.stampTemplate.preset != null) {
                            LiveStamp(
                                project.name, template.copy(recordedAddress = previewAddress), model.nextCaptureNote,
                                previewFix, heading, previewMap,
                                frame,
                            )
                            if (canConfigure) {
                                PreviewTool(
                                    R.drawable.lucide_sliders_horizontal, "Edit active stamp", enabled = true,
                                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                                    onClick = {
                                        studioImage = bound.view.stampBackdrop()
                                        openStampEditor = true
                                        showTemplates = true
                                    },
                                )
                            }
                        }
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (bound.camera.cameraInfo.hasFlashUnit()) {
                                PreviewTool(
                                    if (torchOn) R.drawable.lucide_flashlight else R.drawable.lucide_flashlight_off,
                                    if (torchOn) "Turn light off" else "Turn light on", canConfigure,
                                ) {
                                    torchOn = !torchOn
                                    bound.camera.cameraControl.enableTorch(torchOn)
                                }
                            }
                            if (mode == CaptureMode.VIDEO) {
                                PreviewTool(
                                    if (recordAudio) R.drawable.lucide_mic else R.drawable.lucide_mic_off,
                                    if (recordAudio) "Mute clip recording" else "Record clip with sound", canConfigure,
                                ) {
                                    if (activity.hasPermission(Manifest.permission.RECORD_AUDIO)) {
                                        recordAudio = !recordAudio
                                    } else if (askedForAudio && !activity.shouldShowRequestPermissionRationale(
                                            Manifest.permission.RECORD_AUDIO,
                                        )
                                    ) {
                                        activity.openApplicationSettings()
                                    } else {
                                        askedForAudio = true
                                        audioRequest.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            }
                            if (bound.canFlip) {
                                PreviewTool(R.drawable.lucide_switch_camera, "Switch camera", canConfigure) {
                                    session = null
                                    torchOn = false
                                    onChangeLens(!frontFacing)
                                }
                            }
                            PreviewTool(
                                R.drawable.lucide_notebook_pen,
                                if (model.nextCaptureNote.isBlank()) "Add capture note" else "Edit capture note",
                                canConfigure,
                            ) { showNote = true }
                        }
                        CameraZoom(
                            camera = bound.camera,
                            enabled = canZoom,
                            modifier = Modifier.align(if (landscape) Alignment.BottomEnd else Alignment.CenterEnd).padding(end = 8.dp, bottom = if (landscape) 8.dp else 0.dp),
                        )
                        if (mode == CaptureMode.PHOTO) {
                            PhotoRatioControl(
                                photoRatio, canConfigure, Modifier.align(if (landscape) Alignment.BottomStart else Alignment.CenterStart)
                                    .padding(start = 8.dp, bottom = if (landscape) 8.dp else 0.dp),
                            ) {
                                if (photoRatio != it) {
                                    session = null
                                    torchOn = false
                                    photoRatio = it
                                }
                            }
                        }
                        if (status != null) {
                            val seconds = status.elapsedSeconds
                            FinchText(
                                (if (status.paused) "Paused " else "") +
                                    String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60),
                                color = Color.White,
                                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                                    .background(Color(0xdd762b26), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    if (bound == null || model.busy || model.recordingFinishing) {
                        FinchSpinner(
                            modifier = Modifier.size(34.dp),
                            color = Color(0xffe1ebcc),
                        )
                    }
                } else {
                    val cameraIsBlocked = askedForCamera &&
                        !activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        FinchIcon(
                            R.drawable.lucide_camera,
                            contentDescription = null,
                            tint = Color(0xffd5e0c4),
                            modifier = Modifier.size(40.dp),
                        )
                        FinchText(
                            if (bindFailed) "Camera unavailable" else "Camera access needed",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            color = Color(0xfff0f3e9),
                        )
                        FinchButton(
                            onClick = {
                                when {
                                    bindFailed -> {
                                        bindFailed = false
                                        retry++
                                    }
                                    cameraIsBlocked -> activity.openApplicationSettings()
                                    else -> {
                                        askedForCamera = true
                                        cameraRequest.launch(Manifest.permission.CAMERA)
                                    }
                                }
                            },
                        ) {
                            FinchText(
                                when {
                                    bindFailed -> "Retry camera"
                                    cameraIsBlocked -> "Open camera settings"
                                    else -> "Allow camera"
                                },
                            )
                        }
                    }
                }
            }
        }

        val albumAction: @Composable (Modifier) -> Unit = { control ->
            FinchTextButton(
                onClick = { project?.let(model::openAlbum) },
                enabled = project != null && canConfigure,
                modifier = control,
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                if (recent != null) {
                    val item = recent ?: return@FinchTextButton
                    CameraControl("Album") {
                        MediaThumbnail(model.repository.originalFile(item), item.isVideo, Modifier.size(28.dp))
                    }
                } else {
                    CameraControl("Album") {
                        FinchIcon(R.drawable.lucide_folder_open, null, Modifier.size(22.dp))
                    }
                }
            }
        }
        val shutterAction: @Composable () -> Unit = {
            val ready = cameraGranted && session != null && project != null && !model.busy && !model.recordingFinishing
            val shutterLabel = when {
                status != null -> "Stop recording"
                mode == CaptureMode.VIDEO -> "Record clip"
                else -> "Take photo"
            }
            FinchFilledIconButton(
                onClick = {
                    val bound = session
                    val freshFix = viewfinderSample?.takeIf { activeLocation }?.let { (fix, sampledAt) ->
                        val age = fix.ageMillis + SystemClock.elapsedRealtime() - sampledAt
                        fix.copy(ageMillis = age).takeIf { age <= 60_000L }
                    }
                    when {
                        status != null -> model.stopVideo()
                        bound?.video != null -> model.startVideo(bound.video, recordAudio, heading, freshFix, previewAddress)
                        bound?.image != null -> model.capture(bound.image, heading, freshFix, previewAddress)
                    }
                },
                enabled = ready || (status != null && !model.recordingFinishing),
                modifier = Modifier.size(if (landscape) 64.dp else 74.dp).semantics { contentDescription = shutterLabel }
                    .testTag("shutter"),
            ) {
                Box(
                    modifier = Modifier.size(if (landscape) 46.dp else 54.dp).border(
                        2.dp, shutterRingColor(ready || status != null), CircleShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (status != null) {
                        FinchIcon(R.drawable.lucide_square, null, Modifier.size(32.dp))
                    } else if (mode == CaptureMode.VIDEO) {
                        Box(Modifier.size(34.dp).background(Color(0xffff9c8e), CircleShape))
                    }
                }
            }
        }
        val templateAction: @Composable (Modifier) -> Unit = { control ->
            FinchTextButton(
                onClick = {
                    if (status != null) {
                        model.toggleVideoPause()
                    } else {
                        openStampEditor = false
                        showTemplates = true
                    }
                },
                enabled = !model.busy && !model.recordingFinishing,
                modifier = control.testTag("templates"),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                val label = when {
                    status?.paused == true -> "Resume"
                    status != null -> "Pause"
                    else -> "Templates"
                }
                val activeName = remember(model.stampLibrary, template) {
                    model.stampLibrary.entries.firstOrNull { it.value == template }?.key
                        ?: template.displayName ?: "Clean photo"
                }
                CameraControl(label, activeName.takeIf { status == null }) {
                    val icon = when {
                        status?.paused == true -> R.drawable.lucide_play
                        status != null -> R.drawable.lucide_pause
                        else -> R.drawable.lucide_file_text
                    }
                    FinchIcon(icon, null, Modifier.size(22.dp))
                }
            }
        }
        val modeActions: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CaptureMode.entries.forEach { option ->
                        FinchChip(
                            selected = mode == option,
                            onClick = {
                                if (mode != option) {
                                    session = null
                                    bindFailed = false
                                    torchOn = false
                                    model.setCaptureMode(option)
                                }
                            },
                            label = { FinchText(if (option == CaptureMode.PHOTO) "Photo" else "Video") },
                            enabled = canConfigure,
                            modifier = Modifier.testTag(if (option == CaptureMode.PHOTO) "photoMode" else "videoMode"),
                        )
                    }
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                viewfinder(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.width(168.dp).fillMaxHeight().testTag("landscapeCaptureRail")
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    shutterAction()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        albumAction(Modifier.weight(1f))
                        templateAction(Modifier.weight(1f))
                    }
                    modeActions()
                }
            }
        } else {
            viewfinder(Modifier.fillMaxWidth().weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                albumAction(Modifier.weight(1f))
                shutterAction()
                templateAction(Modifier.weight(1f))
            }
            modeActions()
        }
    }
    if (showTemplates) {
        StampTemplateSheet(
            model.stampTemplate,
            startEditing = openStampEditor,
            onApply = {
                model.applyStampTemplate(it)
                showTemplates = false
                studioImage = null
            },
            onDismiss = { showTemplates = false; studioImage = null },
            library = model.stampLibrary,
            onSaveTemplate = model::saveStamp,
            onDeleteTemplate = model::deleteStamp,
            onCustomize = { if (studioImage == null) studioImage = session?.view?.stampBackdrop() },
            onPreviewFraming = { studioImage = session?.view?.stampBackdrop() },
            captureFrameRatio = session?.view?.let { view ->
                if (view.height > 0 && view.width > 0) view.width.toFloat() / view.height else null
            },
            libraryModel = model,
            preview = project?.let {
                val instant = remember { Instant.now() }
                StampPreview(
                    image = studioImage,
                    project = it.name,
                    note = model.nextCaptureNote,
                    time = instant.toEpochMilli(),
                    offset = ZoneId.systemDefault().rules.getOffset(instant).totalSeconds / 60,
                    location = previewFix,
                    headingDegrees = heading,
                    recordedAddress = previewAddress,
                )
            },
        )
    }
    if (showNote) {
        CaptureNoteDialog(model.nextCaptureNote, onSave = {
            model.updateNextCaptureNote(it)
            showNote = false
        }, onDismiss = { showNote = false })
    }
    if (showAddress) {
        CaptureAddressDialog(
            address = model.stampTemplate.address,
            automaticAddress = template.copy(address = "", showAddress = true, recordedAddress = previewAddress)
                .displayAddress(includeRecorded = true),
            gpsEnabled = activeLocation,
            hasFix = previewFix != null,
            addressLookupFinished = addressSample != null,
            locationTimedOut = locationTimedOut,
            stampUsesLocation = stampUsesLocation,
            needsDeviceLocation = locationGranted && !deviceLocationEnabled,
            onRetryGps = { locationRefresh++ },
            onToggleGps = {
                when {
                    activeLocation -> model.setLocation(false)
                    locationGranted -> {
                        model.setLocation(true)
                        if (!activity.isDeviceLocationEnabled()) openDeviceLocationSettings()
                    }
                    askedForLocation && !activity.shouldShowRequestPermissionRationale(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                    ) -> {
                        awaitingAppPermission = true
                        activity.openApplicationSettings()
                    }
                    else -> {
                        askedForLocation = true
                        locationRequest.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }
                }
            },
            onSave = {
                val stamp = model.stampTemplate
                val selection = if (stamp.preset == null && it.isNotEmpty()) {
                    stamp.copy(preset = StampPreset.FIELD_NOTE, address = it)
                } else {
                    stamp.copy(address = it)
                }
                model.applyStampTemplate(selection)
                showAddress = false
            },
            onDismiss = { showAddress = false },
        )
    }
}

@Composable
private fun LiveStamp(
    project: String,
    template: StampTemplate,
    note: String,
    location: LocationFix?,
    heading: Float?,
    map: Bitmap?,
    modifier: Modifier,
) {
    val logo = rememberStampLogo(template.logoId.takeIf { template.showLogo })
    val instant by produceState(Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(60_000L - value.toEpochMilli() % 60_000L)
        }
    }
    val details = remember(project, template, note, instant, logo, location, heading, map) {
        val offset = ZoneId.systemDefault().rules.getOffset(instant).totalSeconds / 60
        stampDetails(
            project, note, instant.toEpochMilli(), offset, location, template,
            logo = logo, headingDegrees = heading, map = map,
        )
    }
    CaptureStamp(details, modifier)
}

@Composable
private fun CaptureStamp(details: StampDetails, modifier: Modifier) {
    Canvas(modifier) {
        drawIntoCanvas { canvas -> drawStamp(canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), details) }
    }
}

@Composable
private fun PreviewTool(
    icon: Int,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FinchIconButton(onClick, enabled = enabled, modifier = modifier) {
        Box(Modifier.size(38.dp).background(Color(0xcc20271d), CircleShape), contentAlignment = Alignment.Center) {
            FinchIcon(icon, label, Modifier.size(20.dp), tint = Color.White)
        }
    }
}

private enum class PhotoRatio(val label: String, val landscapeRatio: Float?) {
    FOUR_THREE("4:3", 4f / 3f),
    SQUARE("1:1", 1f),
    WIDE("16:9", 16f / 9f),
    FULL("Full", null),
}

@Composable
private fun PhotoRatioControl(
    ratio: PhotoRatio,
    enabled: Boolean,
    modifier: Modifier,
    onSelect: (PhotoRatio) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        FinchBanner(
            onClick = { expanded = true },
            enabled = enabled,
            shape = CircleShape,
            color = Color(0xcc20271d),
            contentColor = Color.White,
            modifier = Modifier.testTag("photoAspectRatio").semantics {
                contentDescription = "Photo aspect ratio, ${ratio.label}"
            },
        ) {
            FinchText(ratio.label, Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge)
        }
        FinchMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PhotoRatio.entries.forEach { choice ->
                FinchMenuItem(
                    text = { FinchText(choice.label) },
                    modifier = Modifier.testTag("photoRatio" + choice.name).semantics { selected = choice == ratio },
                    onClick = {
                        expanded = false
                        onSelect(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun CameraControl(label: String, detail: String? = null, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        FinchText(label, modifier = Modifier.padding(top = 4.dp), textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        detail?.let {
            FinchText(
                it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun shutterRingColor(enabled: Boolean): Color = if (enabled) {
    MaterialTheme.colorScheme.onPrimary
} else {
    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
}

private fun Activity.openApplicationSettings() {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
}

private data class BoundCamera(
    val camera: Camera,
    val image: ImageCapture?,
    val video: VideoCamera?,
    val canFlip: Boolean,
    val view: PreviewView,
)

private fun PreviewView.stampBackdrop(): Bitmap? {
    val frame = bitmap ?: return null
    val scale = minOf(1f, 512f / maxOf(frame.width, frame.height))
    if (scale == 1f) return frame
    val small = Bitmap.createScaledBitmap(
        frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true,
    )
    if (small !== frame) frame.recycle()
    return small
}

@Composable
private fun CameraPreview(
    retry: Int,
    mode: CaptureMode,
    frontFacing: Boolean,
    modifier: Modifier,
    onBound: (BoundCamera?) -> Unit,
    onError: () -> Unit,
    onRecordingError: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember(context, retry, mode, frontFacing) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var previewSize by remember(view) { mutableStateOf(IntSize.Zero) }
    key(view) {
        AndroidView(factory = { view }, modifier = modifier.onSizeChanged { previewSize = it }.testTag("captureFrame"))
    }

    val measured = previewSize.width > 0 && previewSize.height > 0
    if (!measured) return
    DisposableEffect(owner, view, previewSize) {
        val viewportSize = previewSize
        val future = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build()
        val image = if (mode == CaptureMode.PHOTO) ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() else null
        val video = if (mode == CaptureMode.VIDEO) VideoCamera { onRecordingError() } else null
        val capture = image ?: checkNotNull(video).capture
        var provider: ProcessCameraProvider? = null
        var bound: BoundCamera? = null
        var disposed = false
        val executor = ContextCompat.getMainExecutor(context)
        val orientation = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                val rotation = when (degrees) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    ORIENTATION_UNKNOWN -> return
                    else -> Surface.ROTATION_0
                }
                image?.targetRotation = rotation
            }
        }
        val streamObserver = Observer<PreviewView.StreamState> { state ->
            onBound(bound.takeIf { state == PreviewView.StreamState.STREAMING })
        }
        view.previewStreamState.observe(owner, streamObserver)
        future.addListener({
            if (!disposed) {
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val hasBack = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                    val hasFront = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    val selector = if ((frontFacing && hasFront) || !hasBack) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val rotation = view.display?.rotation ?: Surface.ROTATION_0
                    preview.targetRotation = rotation
                    image?.targetRotation = rotation
                    video?.updateRotation(rotation)
                    preview.setSurfaceProvider(view.surfaceProvider)
                    val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture)
                    val viewport = ViewPort.Builder(Rational(viewportSize.width, viewportSize.height), rotation)
                        .setScaleType(ViewPort.FILL_CENTER)
                        .build()
                    group.setViewPort(viewport)
                    if (video != null) group.addEffect(video.effect)
                    val camera = cameraProvider.bindToLifecycle(owner, selector, group.build())
                    bound = BoundCamera(camera, image, video, hasBack && hasFront, view)
                    if (view.previewStreamState.value == PreviewView.StreamState.STREAMING) onBound(bound)
                    if (orientation.canDetectOrientation()) orientation.enable()
                } catch (_: Exception) {
                    onError()
                }
            }
        }, executor)

        onDispose {
            disposed = true
            orientation.disable()
            view.previewStreamState.removeObserver(streamObserver)
            provider?.unbind(preview, capture)
            video?.close()
            onBound(null)
        }
    }
}
