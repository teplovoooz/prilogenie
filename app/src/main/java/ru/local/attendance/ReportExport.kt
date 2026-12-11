package ru.local.attendance

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class ReportActions(val export: (Event) -> Unit, val chooseFolder: () -> Unit, val folderRevision: Int)

@Composable
internal fun reportActions(db: Records, folder: ReportFolder, notify: (String) -> Unit): ReportActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var eventId by rememberSaveable { mutableLongStateOf(0L) }
    var title by rememberSaveable { mutableStateOf("") }
    var filename by rememberSaveable { mutableStateOf("") }
    var nameDialog by rememberSaveable { mutableStateOf(false) }
    var folderDialog by rememberSaveable { mutableStateOf(false) }
    var folderRevision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    suspend fun export() {
        try {
            val rows = db.snapshot(eventId).map { listOf(it.surname, it.name, it.groupCode) }
            val total = context.getString(R.string.report_total, rows.size)
            val headers = intArrayOf(R.string.report_number, R.string.last_name, R.string.first_name, R.string.group_label)
                .map { context.getString(it) }.toTypedArray()
            val saved = folder.save(filename) { WordReport.write(it, title, rows, total, headers) }
            notify(context.getString(R.string.report_saved_name, saved))
            filename = ""
        } catch (e: CancellationException) { throw e }
        catch (e: MessageError) {
            if (e.resource == R.string.folder_required) folderDialog = true
            else notify(context.getString(R.string.save_failed, context.getString(e.resource)))
        } catch (e: Exception) {
            notify(context.getString(R.string.save_failed, context.getString(R.string.file_unavailable)))
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            busy = true
            scope.launch {
                try {
                    folder.rememberFolder(uri)
                    folderRevision++
                    if (filename.isNotEmpty()) export()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    notify(context.getString(R.string.folder_failed))
                    folderDialog = true
                } finally { busy = false }
            }
        }
    }
    if (nameDialog) AlertDialog(
        onDismissRequest = { nameDialog = false },
        title = { Text(context.getString(R.string.export_word)) },
        text = {
            OutlinedTextField(filename, { filename = it }, singleLine = true,
                label = { Text(context.getString(R.string.filename)) })
        },
        confirmButton = {
            TextButton(enabled = filename.isNotBlank(), onClick = {
                nameDialog = false
                busy = true
                scope.launch { try { export() } finally { busy = false } }
            }) { Text(context.getString(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = { nameDialog = false }) { Text(context.getString(R.string.cancel)) } }
    )
    if (folderDialog) AlertDialog(
        onDismissRequest = { folderDialog = false },
        title = { Text(context.getString(R.string.choose_reports_folder)) },
        text = { Text(context.getString(R.string.folder_help)) },
        confirmButton = {
            TextButton(onClick = {
                folderDialog = false
                try { pick.launch(ReportFolder.picker()) }
                catch (_: android.content.ActivityNotFoundException) {
                    notify(context.getString(R.string.picker_unavailable))
                }
            }) { Text(context.getString(R.string.choose_folder)) }
        },
        dismissButton = { TextButton(onClick = { folderDialog = false }) { Text(context.getString(R.string.cancel)) } }
    )
    return ReportActions(
        export = { event ->
            if (!busy) {
                eventId = event.id
                title = event.title
                filename = event.title
                nameDialog = true
            }
        },
        chooseFolder = {
            if (!busy) {
                filename = ""
                folderDialog = true
            }
        },
        folderRevision = folderRevision
    )
}
