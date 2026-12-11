package app.workphotolog.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import com.composeunstyled.UnstyledToggleSwitch
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TemplateTransferPanel(
    model: WorkPhotoModel,
    exportName: String?,
    onExportNameHandled: () -> Unit,
    onImported: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = model.stampLibrary
    val transfer = model.templateTransfer
    var exportAll by rememberSaveable { mutableStateOf(false) }
    var includeText by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf<TemplatePack?>(null) }
    var working by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }

    fun runTransfer(error: String, action: suspend () -> Unit) {
        if (working) return
        working = true
        status = null
        failed = false
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                status = (failure as? TemplateTransferException)?.message ?: error
                failed = true
            } finally {
                working = false
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTransfer("Couldn't read this template file. Try choosing another Sitefinch template file.") {
            preview = transfer.read(uri)
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = model.pendingTemplateExport
        model.pendingTemplateExport = null
        if (uri != null) runTransfer("Couldn't save the template file. Try another folder.") {
            transfer.save(uri, checkNotNull(bytes))
            status = "Template file saved."
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LibraryAction(
            "Import file",
            onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            enabled = !working && !model.busy,
            icon = R.drawable.lucide_download,
            primary = library.isEmpty() && !working && !model.busy,
        )
        LibraryAction("Export all", enabled = library.isNotEmpty() && !working && !model.busy,
            icon = R.drawable.lucide_upload, onClick = {
                includeText = false
                exportAll = true
            },
        )
    }
    val feedback = if (working) "Processing template file…" else status
    feedback?.let {
        LibraryText(
            it,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val selected = if (exportAll) library else exportName?.let { name -> library[name]?.let { mapOf(name to it) } }
    if (selected != null && selected.isNotEmpty()) {
        fun closeExport() {
            exportAll = false
            includeText = false
            onExportNameHandled()
        }
        fun export(toFiles: Boolean) {
            val keepText = includeText
            closeExport()
            runTransfer("Couldn't export templates. Check storage and try again.") {
                val bytes = transfer.prepare(selected, keepText)
                if (toFiles) {
                    model.pendingTemplateExport = bytes
                    try {
                        save.launch("Sitefinch-templates.json")
                    } catch (failure: RuntimeException) {
                        model.pendingTemplateExport = null
                        throw failure
                    }
                } else {
                    context.shareFile(transfer.share(bytes))
                }
            }
        }
        LibraryPrompt(
            title = if (exportAll) "Export saved templates" else "Export template",
            onDismiss = ::closeExport,
            confirm = { LibraryAction("Share file", { export(false) }, icon = R.drawable.lucide_upload, primary = true) },
            secondary = { LibraryAction("Save to Files", { export(true) }) },
        ) {
            val colors = MaterialTheme.colorScheme
            LibraryText("The file includes template names, layouts, and logos. Your photos and capture history stay here.")
            Row(
                Modifier.toggleable(includeText, role = Role.Switch, onValueChange = { includeText = it }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LibraryText("Include saved text", style = MaterialTheme.typography.titleSmall)
                    LibraryText(
                        "Adds text entered in the stamp, including names, addresses and contact details.",
                        color = colors.onSurfaceVariant,
                    )
                }
                UnstyledToggleSwitch(
                    toggled = includeText,
                    modifier = Modifier.size(width = 54.dp, height = 32.dp),
                    shape = RoundedCornerShape(10.dp),
                    backgroundColor = if (includeText) colors.primary else colors.surfaceContainerHighest,
                    contentPadding = PaddingValues(5.dp),
                ) {
                    Box(
                        Modifier.size(22.dp).background(
                            if (includeText) colors.onPrimary else colors.onSurfaceVariant, RoundedCornerShape(6.dp),
                        ),
                    )
                }
            }
        }
    }

    preview?.let { pack ->
        val names = pack.templates.keys.toList()
        LibraryPrompt(
            title = if (names.size == 1) "Import template?" else "Import ${names.size} templates?",
            onDismiss = { preview = null },
            confirm = {
                LibraryAction("Import", icon = R.drawable.lucide_download, primary = true, onClick = {
                    preview = null
                    runTransfer("Couldn't import templates. Check storage and try again.") {
                        val added = model.importTemplates(pack)
                        if (added > 0) onImported()
                        status = when (added) {
                            0 -> "These templates are already saved."
                            1 -> "1 template added to Saved."
                            else -> "$added templates added to Saved."
                        }
                    }
                })
            },
            secondary = { LibraryAction("Cancel", { preview = null }, outlined = false) },
        ) {
            LibraryText(names.take(3).joinToString("\n") + if (names.size > 3) "\n+${names.size - 3} more" else "")
            LibraryText("Existing templates stay intact. Different templates with the same name get a numbered copy.")
        }
    }
}
