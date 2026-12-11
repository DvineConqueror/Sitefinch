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
import androidx.compose.material3.MaterialTheme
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
        FinchSheet(onDismiss = onClose) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FinchText(
                        "Settings", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    FinchIconButton(onClick = onClose) { FinchIcon(R.drawable.lucide_x, "Close settings") }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 590.dp).verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SettingsHeading("Appearance")
                    AppearanceChoices(model)
                    FinchRule()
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
                    FinchRule()
                    SettingsHeading("Library backup")
                    FinchText("Save your projects, captures and styles to a ZIP. Restore merges them into this library.",
                        style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FinchTextButton(enabled = !model.captureLocked, onClick = {
                            backup.launch("Sitefinch-${LocalDate.now()}.zip")
                        }) { FinchText("Create backup") }
                        FinchTextButton(enabled = !model.captureLocked, onClick = {
                            restore.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
                        }) { FinchText("Restore backup") }
                    }
                    FinchRule()
                    SettingsHeading("App updates")
                    FinchText("Installed version ${updater.installedVersion}", style = MaterialTheme.typography.bodyMedium)
                    if (updater.updatesSupported) {
                        FinchTextButton(enabled = !checking && progress == null, onClick = { check(manual = true) }) {
                            FinchText("Check for updates")
                        }
                    } else {
                        FinchText("In-app updates require the signed ARM64 build.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    status?.let { FinchText(it, style = MaterialTheme.typography.bodySmall) }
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
    FinchDialog(
        onDismissRequest = ::dismiss,
        title = { FinchText("Sitefinch ${release.version} is available") },
        text = {
            Column(
                Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FinchText("Download from GitHub, then confirm the update in Android.")
                if (release.notes.isNotBlank()) FinchText(release.notes, style = MaterialTheme.typography.bodySmall)
                progress?.let {
                    FinchProgress(progress = { it }, modifier = Modifier.fillMaxWidth())
                    FinchText("Downloading… ${(it * 100).toInt()}%")
                }
                if (!checking) status?.let { FinchText(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            FinchButton(enabled = progress == null, onClick = {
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
            }) { FinchText("Download update") }
        },
        dismissButton = { FinchTextButton(enabled = progress == null, onClick = ::dismiss) { FinchText("Later") } },
    )
}

@Composable
private fun SettingsHeading(title: String) {
    FinchText(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun AppearanceChoices(model: WorkPhotoModel) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in AppAppearance.entries) {
            FinchChip(
                selected = model.appearance == mode,
                onClick = { model.setAppearance(mode) },
                label = { FinchText(mode.label) },
                leadingIcon = if (model.appearance == mode) ({
                    FinchIcon(R.drawable.lucide_check, null, Modifier.size(18.dp))
                }) else null,
            )
        }
    }
    FinchText("Color theme", style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (palette in AppPalette.entries) {
            if (palette == AppPalette.WALLPAPER && Build.VERSION.SDK_INT < 31) continue
            FinchChip(
                selected = model.palette == palette,
                onClick = { model.setPalette(palette) },
                label = { FinchText(palette.label) },
                leadingIcon = {
                    FinchIcon(
                        if (model.palette == palette) R.drawable.lucide_check else R.drawable.lucide_palette,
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
