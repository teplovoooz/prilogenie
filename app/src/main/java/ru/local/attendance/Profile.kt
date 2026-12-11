package ru.local.attendance

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ProfilePage { HOME, FILES, LETTER, MAIL_SETTINGS }

@Composable
internal fun Profile(
    folder: ReportFolder, reportActions: ReportActions, dark: Boolean, setDark: (Boolean) -> Unit,
    notify: (String) -> Unit, close: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember(context) { MailSettings(context) }
    var page by rememberSaveable { mutableStateOf(ProfilePage.HOME) }
    var appearance by rememberSaveable { mutableStateOf(false) }
    var chosenUri by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenName by rememberSaveable { mutableStateOf("") }
    fun back() {
        when (page) {
            ProfilePage.HOME -> close()
            ProfilePage.LETTER -> page = ProfilePage.FILES
            else -> page = ProfilePage.HOME
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = ::back) { Text(context.getString(R.string.back)) }
        when (page) {
            ProfilePage.HOME -> {
                Text(context.getString(R.string.profile), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = { appearance = true }) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(context.getString(R.string.settings), Modifier.padding(start = 8.dp))
                }
                TextButton(onClick = { page = ProfilePage.FILES }) { Text(context.getString(R.string.send_file)) }
                TextButton(onClick = { page = ProfilePage.MAIL_SETTINGS }) { Text(context.getString(R.string.mail_settings)) }
            }
            ProfilePage.FILES -> ReportList(folder, reportActions) { file ->
                chosenUri = file.uri.toString()
                chosenName = file.name
                page = ProfilePage.LETTER
            }
            ProfilePage.LETTER -> chosenUri?.let {
                Letter(folder, ReportFile(Uri.parse(it), chosenName, 0), settings, notify) { page = ProfilePage.FILES }
            }
            ProfilePage.MAIL_SETTINGS -> MailSettingsPage(settings, notify)
        }
    }
    if (appearance) AppearanceDialog(dark, setDark) { appearance = false }
}

@Composable
private fun ReportList(folder: ReportFolder, reportActions: ReportActions, choose: (ReportFile) -> Unit) {
    val context = LocalContext.current
    var files by remember { mutableStateOf<List<ReportFile>?>(null) }
    var error by remember { mutableIntStateOf(0) }
    LaunchedEffect(folder, reportActions.folderRevision) {
        error = 0
        files = null
        try { files = folder.list() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = if (e is MessageError) e.resource else R.string.report_list_failed
            files = emptyList()
        }
    }
    Text(context.getString(R.string.send_file), style = MaterialTheme.typography.headlineSmall)
    val reports = files
    when {
        reports == null -> CircularProgressIndicator(Modifier.padding(12.dp))
        reports.isEmpty() -> {
            val message = if (error == 0 || error == R.string.folder_required) R.string.no_word_reports else error
            Text(context.getString(message), Modifier.padding(vertical = 12.dp))
            if (error != 0) TextButton(onClick = reportActions.chooseFolder) {
                Text(context.getString(R.string.choose_reports_folder))
            }
        }
        else -> {
            val locale = Locale.forLanguageTag(context.interfaceLanguage())
            val format = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
            LazyColumn {
                items(reports, key = { it.uri.toString() }) { file ->
                    ListItem(headlineContent = { Text(file.name) }, supportingContent = {
                        Text(if (file.modifiedAt > 0) format.format(Date(file.modifiedAt)) else context.getString(R.string.date_unspecified))
                    }, modifier = Modifier.clickable { choose(file) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun Letter(folder: ReportFolder, file: ReportFile, settings: MailSettings,
    notify: (String) -> Unit, fileMissing: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val template = remember(settings) { settings.template() }
    val addresses = remember(settings) { settings.addresses() }
    var recipient by rememberSaveable { mutableStateOf("") }
    var subject by rememberSaveable { mutableStateOf(template.subject) }
    var body by rememberSaveable { mutableStateOf(template.body) }
    var saveAddress by rememberSaveable { mutableStateOf(false) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var addressMenu by remember { mutableStateOf(false) }
    var clients by remember { mutableStateOf<List<MailApp>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    suspend fun open(client: MailApp) {
        try {
            if (!folder.canRead(file)) {
                notify(context.getString(R.string.report_missing))
                fileMissing()
            } else {
                context.startActivity(mailIntent(file, recipient, subject, body, client.packageName))
            }
        } catch (_: ActivityNotFoundException) { notify(context.getString(R.string.no_mail_app)) }
        catch (_: SecurityException) { notify(context.getString(R.string.report_missing)) }
    }

    fun openWith(client: MailApp) {
        clients = emptyList()
        busy = true
        scope.launch {
            try { open(client) }
            finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(file.name, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(recipient, { recipient = it; invalid = false }, Modifier.fillMaxWidth(),
            enabled = !busy, singleLine = true, isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            label = { Text(context.getString(R.string.email_to)) },
            supportingText = if (invalid) ({ Text(context.getString(R.string.bad_email)) }) else null)
        if (addresses.isNotEmpty()) Box {
            TextButton(onClick = { addressMenu = true }, enabled = !busy) {
                Text(context.getString(R.string.saved_addresses))
            }
            DropdownMenu(expanded = addressMenu, onDismissRequest = { addressMenu = false }) {
                addresses.forEach { address ->
                    DropdownMenuItem(text = { Text(address) }, onClick = {
                        recipient = address
                        invalid = false
                        addressMenu = false
                    })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(saveAddress, { saveAddress = it }, enabled = !busy)
            Text(context.getString(R.string.remember_address), Modifier.clickable(enabled = !busy) { saveAddress = !saveAddress })
        }
        MailFields(subject, { subject = it }, body, { body = it }, enabled = !busy)
        Button(enabled = !busy, onClick = {
            if (!validAddress(recipient)) {
                invalid = true
            } else {
                if (saveAddress) settings.remember(recipient.trim())
                busy = true
                scope.launch {
                    try {
                        if (!folder.canRead(file)) {
                            notify(context.getString(R.string.report_missing))
                            fileMissing()
                            return@launch
                        }
                        val apps = withContext(Dispatchers.IO) { mailApps(context) }
                        when (apps.size) {
                            0 -> notify(context.getString(R.string.no_mail_app))
                            1 -> open(apps.single())
                            else -> clients = apps
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { notify(context.getString(R.string.no_mail_app)) }
                    finally { busy = false }
                }
            }
        }) { Text(context.getString(R.string.open_letter)) }
    }
    if (clients.isNotEmpty()) {
        fun dismiss() { clients = emptyList(); busy = false }
        AlertDialog(onDismissRequest = ::dismiss, title = { Text(context.getString(R.string.choose_mail_app)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    clients.forEach { client -> TextButton(onClick = { openWith(client) }) { Text(client.label) } }
                }
            }, confirmButton = { TextButton(onClick = ::dismiss) { Text(context.getString(R.string.cancel)) } })
    }
}

@Composable
private fun MailSettingsPage(settings: MailSettings, notify: (String) -> Unit) {
    val context = LocalContext.current
    val template = remember(settings) { settings.template() }
    var addresses by remember { mutableStateOf(settings.addresses()) }
    var subject by rememberSaveable { mutableStateOf(template.subject) }
    var body by rememberSaveable { mutableStateOf(template.body) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(context.getString(R.string.mail_settings), style = MaterialTheme.typography.headlineSmall)
            MailFields(subject, { subject = it }, body, { body = it })
            Button(onClick = {
                settings.save(MailTemplate(subject, body))
                notify(context.getString(R.string.mail_template_saved))
            }) { Text(context.getString(R.string.save)) }
            Text(context.getString(R.string.saved_addresses), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp))
            if (addresses.isEmpty()) Text(context.getString(R.string.no_saved_addresses))
        }
        items(addresses, key = { it }) { address ->
            ListItem(headlineContent = { Text(address) }, trailingContent = {
                TextButton(onClick = { settings.remove(address); addresses = settings.addresses() },
                    modifier = Modifier.testTag("remove-address-$address")) {
                    Text(context.getString(R.string.delete))
                }
            })
        }
    }
}

@Composable
private fun MailFields(subject: String, changeSubject: (String) -> Unit, body: String, changeBody: (String) -> Unit,
    enabled: Boolean = true) {
    val context = LocalContext.current
    OutlinedTextField(subject, changeSubject, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(context.getString(R.string.email_subject)) })
    OutlinedTextField(body, changeBody, Modifier.fillMaxWidth(), enabled = enabled, minLines = 4,
        label = { Text(context.getString(R.string.email_body)) })
}
