package app.workphotolog.android

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SitefinchSettings(model: WorkPhotoModel, visible: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val updater = remember(context) { ReleaseUpdater(context) }
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf<ReleaseUpdate?>(null) }
    var checking by remember { mutableStateOf(false) }
    var lastCheck by remember { mutableStateOf<Long?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var installerPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun install(path: String) {
        try {
            context.startActivity(updater.installIntent(File(path)))
        } catch (_: Exception) {
            model.message("Couldn't open the Android installer. Try updating again.")
        }
    }
    val allowInstall = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val path = installerPath
        installerPath = null
        if (path != null && updater.canInstall()) install(path)
        else model.message("Allow installs from Sitefinch to continue the update.")
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) {
            model.writeBackup(it)
            onClose()
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            model.restoreBackup(it)
            onClose()
        }
    }

    fun check(manual: Boolean) {
        if (!updater.updatesSupported || checking || progress != null) return
        checking = true
        lastCheck = SystemClock.elapsedRealtime()
        status = if (manual) "Checking for updates…" else null
        scope.launch {
            try {
                val release = updater.check()
                available = release?.takeIf { manual || !updater.isDismissed(it) }
                status = if (manual && release == null) "You’re up to date." else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (manual) status = "Couldn't check GitHub. Check your connection and try again."
            } finally {
                checking = false
            }
        }
    }

    LifecycleResumeEffect(updater) {
        val previous = lastCheck
        if (previous == null || SystemClock.elapsedRealtime() - previous >= 6 * 60 * 60 * 1000L) {
            check(manual = false)
        }
        onPauseOrDispose { }
    }

    if (visible && available == null) {
        ModalBottomSheet(
            onDismissRequest = onClose,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            MatchDialogSystemBars()
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Settings", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close settings") }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 590.dp).verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SettingsHeading("Appearance")
                    AppearanceChoices(model)
                    HorizontalDivider()
                    SettingsHeading("Capture")
                    ToggleRow(
                        "Save photos to Gallery",
                        "Saves the photo with its selected stamp. Clean photo saves the original.",
                        model.autoSaveToGallery,
                        model::updateAutoSaveToGallery,
                    )
                    ToggleRow(
                        "Include local code on Gallery copies",
                        "Shows the local photo code when the stamp template includes it.",
                        model.includeCodeInGallery,
                        model::updateIncludeCodeInGallery,
                    )
                    HorizontalDivider()
                    SettingsHeading("Library backup")
                    Text("Save your projects, captures and styles to a ZIP. Restore merges them into this library.",
                        style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(enabled = !model.captureLocked, onClick = {
                            backup.launch("Sitefinch-${LocalDate.now()}.zip")
                        }) { Text("Create backup") }
                        TextButton(enabled = !model.captureLocked, onClick = {
                            restore.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
                        }) { Text("Restore backup") }
                    }
                    HorizontalDivider()
                    SettingsHeading("App updates")
                    Text("Installed version ${updater.installedVersion}", style = MaterialTheme.typography.bodyMedium)
                    if (updater.updatesSupported) {
                        TextButton(enabled = !checking && progress == null, onClick = { check(manual = true) }) {
                            Text("Check for updates")
                        }
                    } else {
                        Text("In-app updates require the signed ARM64 build.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }

    val release = available ?: return
    if (!visible && (model.page != Page.CAMERA || model.captureLocked || model.quickPhoto != null) && progress == null) return
    fun dismiss() {
        if (progress != null) return
        updater.dismiss(release)
        available = null
    }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text("Sitefinch ${release.version} is available") },
        text = {
            Column(
                Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Download from GitHub, then confirm the update in Android.")
                if (release.notes.isNotBlank()) Text(release.notes, style = MaterialTheme.typography.bodySmall)
                progress?.let {
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                    Text("Downloading… ${(it * 100).toInt()}%")
                }
                if (!checking) status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(enabled = progress == null, onClick = {
                status = null
                progress = 0f
                scope.launch {
                    try {
                        val apk = updater.download(release) { progress = it }
                        if (updater.canInstall()) install(apk.path)
                        else {
                            installerPath = apk.path
                            allowInstall.launch(updater.installPermissionIntent())
                        }
                        available = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        installerPath = null
                        status = "Couldn't prepare this update. Check your connection and try again."
                    } finally {
                        progress = null
                    }
                }
            }) { Text("Download update") }
        },
        dismissButton = { TextButton(enabled = progress == null, onClick = ::dismiss) { Text("Later") } },
    )
}

@Composable
private fun SettingsHeading(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun AppearanceChoices(model: WorkPhotoModel) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in AppAppearance.entries) {
            FilterChip(
                selected = model.appearance == mode,
                onClick = { model.setAppearance(mode) },
                label = { Text(mode.label) },
                leadingIcon = if (model.appearance == mode) ({
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                }) else null,
            )
        }
    }
    Text("Color theme", style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (palette in AppPalette.entries) {
            if (palette == AppPalette.WALLPAPER && Build.VERSION.SDK_INT < 31) continue
            FilterChip(
                selected = model.palette == palette,
                onClick = { model.setPalette(palette) },
                label = { Text(palette.label) },
                leadingIcon = {
                    Icon(
                        if (model.palette == palette) Icons.Outlined.Check else Icons.Outlined.Palette,
                        null, Modifier.size(18.dp),
                        tint = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
                            palette.sample ?: MaterialTheme.colorScheme.primary
                        } else MaterialTheme.colorScheme.onSurface,
                    )
                },
            )
        }
    }
}
