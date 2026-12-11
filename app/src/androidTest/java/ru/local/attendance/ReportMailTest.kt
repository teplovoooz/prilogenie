package ru.local.attendance

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.UUID
import java.util.regex.Pattern
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportMailTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val russian = Pattern.compile(".*использовать.*папку.*|use this folder", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)

    private fun clickSystem(selector: BySelector) {
        repeat(4) {
            val item = device.wait(Until.findObject(selector),5000) ?: return@repeat
            try { item.click(); return }
            catch (_: StaleObjectException) { device.waitForIdle(500) }
        }
        error("Android did not show a stable control for $selector")
    }

    @Test fun filenameAndAddressValidation() {
        assertEquals("Матч (3).docx", ReportFolder.nextFilename("Матч.DOCX", setOf("матч.docx","матч (2).docx")))
        assertEquals("Матч_Финал.docx", ReportFolder.nextFilename("Матч/Финал", emptySet()))
        assertTrue(validAddress(" volunteer@example.com "))
        assertFalse(validAddress("volunteer"))
        assertFalse(validAddress("one@example.com, two@example.com"))
    }

    @Test fun verifySettingsAcrossProcesses() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("reportPersistence") ?: return@runBlocking
        val context = instrumentation.targetContext
        val namespace = "report_mail_process_fixture"
        val settings = MailSettings(context, namespace)
        val address = "attendance-restart@example.com"
        val template = MailTemplate("Проверка перезапуска", "Вымышленный шаблон")
        ReportFolder(context).list()
        if (phase == "write") {
            settings.remember(address)
            settings.save(template)
        } else {
            try {
                assertEquals(listOf(address), settings.addresses())
                assertEquals(template, settings.template())
            } finally { context.getSharedPreferences(namespace, Context.MODE_PRIVATE).edit().clear().commit() }
        }
    }

    @Test fun exportReopenAndCompose() = runBlocking<Unit> {
        val context = instrumentation.targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AttendanceDatabase::class.java).build()
        val records = db.records()
        val title = "ATSU-check-${UUID.randomUUID().toString().take(7)}"
        val address = "${title.lowercase()}@example.com"
        val template = MailTemplate("Шаблон $title","Текст $title")
        val preferences = MailSettings(context)
        val original = preferences.template()
        val folder = ReportFolder(context)
        val cleanStart = context.getSharedPreferences("report_folder", Context.MODE_PRIVATE).getString("uri", null) == null
        val localization = context.createConfigurationContext(android.content.res.Configuration().apply {
            setLocale(java.util.Locale.forLanguageTag(ui.activity.interfaceLanguage()))
        })
        fun label(resource: Int) = localization.getString(resource)
        fun text(resource: Int) = ui.onNodeWithText(label(resource))
        fun field(resource: Int) = ui.onNode(hasText(label(resource)) and hasSetTextAction())
        fun tap(resource: Int) = text(resource).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        fun see(value: String) = ui.waitUntil(10000) { ui.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
        fun profile() = ui.onNodeWithContentDescription(label(R.string.profile)).performClick()
        fun launch() = ui.runOnUiThread { ui.activity.setContent { MaterialTheme { Attendance(records) } } }
        fun returnFromExternalApp() {
            device.executeShellCommand("am start -n ${context.packageName}/.MainActivity -f 0x24000000")
            device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)),10000)
        }
        val gameId = records.insert(Event(title,gameDate = today()))
        records.insert(Person(gameId,"Тестов","Илья","001"))
        try {
            launch()
            see(title)
            text(R.string.export_word).performClick()
            ui.onNode(hasText(label(R.string.save)) and hasAnyAncestor(isDialog())).performClick()
            if (cleanStart) {
                text(R.string.choose_folder).performClick()
                device.waitForIdle(1000)
                clickSystem(By.text(russian))
                clickSystem(By.res("android","button1"))
            }
            val first = "$title.docx"
            see(localization.getString(R.string.report_saved_name,first))
            val report = folder.list().single { it.name == first }
            if (cleanStart || DocumentsContract.getDocumentId(report.uri).startsWith("primary:Documents/Посещаемость/")) {
                assertEquals("primary:Documents/Посещаемость/$first", DocumentsContract.getDocumentId(report.uri))
                val files = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = WordReport.MIME
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                        DocumentsContract.buildDocumentUri(report.uri.authority, "primary:Documents/Посещаемость"))
                }
                ui.runOnUiThread { ui.activity.startActivity(files) }
                assertTrue("Android Files did not display the exported report",
                    device.wait(Until.hasObject(By.text(first)),10000))
                returnFromExternalApp()
                see(title)
            }
            val rows = context.contentResolver.openInputStream(report.uri)!!.use(::parseRoster)
            assertEquals(listOf("Тестов"),rows.map { it.surname })
            profile()
            text(R.string.mail_settings).performClick()
            field(R.string.email_subject).performScrollTo().performTextReplacement(template.subject)
            field(R.string.email_body).performScrollTo().performTextReplacement(template.body)
            text(R.string.save).performScrollTo().performClick()
            ui.waitUntil { preferences.template() == template }
            text(R.string.back).performClick()
            text(R.string.send_file).performClick()
            see(first)
            ui.onNodeWithText(first).performClick()
            field(R.string.email_to).performTextInput("invalid")
            tap(R.string.open_letter)
            see(label(R.string.bad_email))
            field(R.string.email_to).performTextReplacement(address)
            field(R.string.email_body).performTextReplacement("Проверка вложения $title")
            tap(R.string.remember_address)
            tap(R.string.open_letter)
            ui.waitUntil(10000) { address in preferences.addresses() }
            val apps = mailApps(context)
            val client = InstrumentationRegistry.getArguments().getString("realMail")?.let { packageName ->
                apps.single { it.packageName == packageName }
            }
            val intent = mailIntent(report,address,template.subject,"Проверка вложения $title",
                client?.packageName ?: "com.google.android.gm")
            assertEquals(report.uri,intent.clipData!!.getItemAt(0).uri)
            assertArrayEquals(arrayOf(address),intent.getStringArrayExtra(Intent.EXTRA_EMAIL))
            assertEquals(template.subject,intent.getStringExtra(Intent.EXTRA_SUBJECT))
            assertEquals("Проверка вложения $title",intent.getStringExtra(Intent.EXTRA_TEXT))
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (client != null) {
                if (apps.size > 1)
                    ui.onNodeWithText(client.label).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                assertTrue(device.wait(Until.hasObject(By.pkg(client.packageName).depth(0)),10000))
                val attachment = device.wait(Until.hasObject(By.textContains(first)),10000) ||
                    device.wait(Until.hasObject(By.descContains(first)),3000)
                if (!attachment) {
                    val screen = java.io.ByteArrayOutputStream().also(device::dumpWindowHierarchy).toString("UTF-8")
                    val ids = Regex("resource-id=\"([^\"]+)\"").findAll(screen)
                        .map { it.groupValues[1] }.distinct().toList()
                    fail("Word attachment missing. Subject visible: ${template.subject in screen}. " +
                        "Current app: ${device.currentPackageName}. Visible controls: $ids")
                }
                val more = Pattern.compile("More options|Другие варианты|Ещё", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
                device.findObject(By.desc(more))?.let { menu ->
                    menu.click()
                    val discard = Pattern.compile("Discard|Удалить черновик", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
                    device.findObject(By.text(discard))?.click()
                }
                returnFromExternalApp()
            } else if (apps.size > 1) {
                tap(R.string.cancel)
            } else if (apps.size == 1) {
                returnFromExternalApp()
            }
            repeat(3) { tap(R.string.back) }
            ui.activityRule.scenario.recreate()
            launch()
            see(title)
            text(R.string.export_word).performClick()
            ui.onNode(hasText(label(R.string.save)) and hasAnyAncestor(isDialog())).performClick()
            val duplicate = "$title (2).docx"
            see(localization.getString(R.string.report_saved_name,duplicate))
            val reopened = ReportFolder(context).list().filter { it.name == first || it.name == duplicate }
            assertEquals(listOf(duplicate,first), reopened.map { it.name })
            profile()
            text(R.string.send_file).performClick()
            see(duplicate)
            ui.onNodeWithText(duplicate).performClick()
            field(R.string.email_subject).assert(hasText(template.subject))
            field(R.string.email_body).assert(hasText(template.body))
            text(R.string.saved_addresses).performClick()
            ui.onNodeWithText(address).performClick()
            field(R.string.email_to).assert(hasText(address))
            DocumentsContract.deleteDocument(context.contentResolver,reopened.first().uri)
            tap(R.string.open_letter)
            see(label(R.string.report_missing))
            text(R.string.back).performClick()
            text(R.string.mail_settings).performClick()
            ui.onNodeWithTag("remove-address-$address").performScrollTo()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            ui.waitUntil { address !in preferences.addresses() }
        } finally {
            preferences.remove(address)
            preferences.save(original)
            runCatching { folder.list() }.getOrDefault(emptyList()).filter { it.name.startsWith(title) }.forEach {
                DocumentsContract.deleteDocument(context.contentResolver,it.uri)
            }
            ui.activityRule.scenario.close()
            db.close()
        }
    }
}
