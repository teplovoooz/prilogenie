package ru.local.attendance

import android.content.Context
import androidx.activity.compose.setContent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class TransferTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private lateinit var database: AttendanceDatabase
    private val db get() = database.records()
    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),AttendanceDatabase::class.java).build()
    }
    @After fun close() { database.close() }
    private fun row(s: String, n: String, g: String) = SourceRow(s,n,g,"$s $n $g")
    private fun see(text: String) = ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun switchLanguageKeepsFanData() = runBlocking {
        val saved = ui.activity.interfaceLanguage()
        val before = Fan.from("Синтетический", "Пётр", "ИС-001")
        val event = db.insert(Event("Товарищеская игра"))
        db.addVisit(Visit(event, db.insertFan(before)))
        try {
            ui.onNodeWithContentDescription(ui.activity.getString(R.string.settings)).performClick()
            ui.onNodeWithText("English").performClick()
            see("Settings")
            ui.onNodeWithText("Done").performClick()
            see("Create event")
            ui.activityRule.scenario.recreate()
            see("Create event")
            ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
            see("Товарищеская игра")
            ui.onNodeWithText("Товарищеская игра").performClick()
            see("Синтетический Пётр")
            ui.onNodeWithText("Group ИС-001").assertExists()
            ui.onNodeWithText("Last name").assertExists()
            val roster = parseRoster("Last name,First name,Group\nСинтетический,Пётр,ИС-001".byteInputStream())
            assertEquals(before,roster.single().card)
            val activity = ui.activity
            val report = ByteArrayOutputStream()
            val headers = listOf(R.string.report_number,R.string.last_name,R.string.first_name,R.string.group_label)
                .map { activity.getString(it) }.toTypedArray()
            assertEquals(listOf("No.","Last name","First name","Group"),headers.toList())
            WordReport.write(report,"Товарищеская игра",listOf(listOf(before.surname,before.name,before.groupCode)),
                activity.getString(R.string.report_total,1),headers)
            assertEquals(before,parseRoster(report.toByteArray().inputStream()).single().card)
        } finally {
            ui.activity.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit().putString("language",saved).commit()
            ui.activityRule.scenario.recreate()
        }
    }

    @Test fun selectedColorSurvivesRecreation() {
        fun settings() = ui.onNodeWithContentDescription("Настройки").performClick()
        settings()
        val original = Accent.values().single { option ->
            ui.onAllNodes(hasText(ui.activity.getString(option.label)) and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        val target = if (original == Accent.BLUE) Accent.ORANGE else Accent.BLUE
        ui.onNodeWithText(ui.activity.getString(target.label)).performScrollTo().performClick()
        try {
            ui.onNodeWithText(ui.activity.getString(target.label)).assertIsSelected()
            ui.onNodeWithText("Готово").performClick()
            ui.activityRule.scenario.recreate()
            settings()
            ui.onNodeWithText(ui.activity.getString(target.label)).assertIsSelected()
        } finally {
            ui.onNodeWithText(ui.activity.getString(original.label)).performScrollTo().performClick()
            ui.onNodeWithText("Готово").performClick()
        }
    }

    @Test fun calendarInsertsDateIntoTitle() = runBlocking {
        assertEquals("Матч 05.01.2027", titleWithGameDate("Матч", "2027-01-05"))
        assertEquals("Матч 05.01.2027 (финал)", titleWithGameDate("Матч 31.12.2026 (финал)", "2027-01-05"))
        ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
        val create = ui.onNodeWithText("Создать мероприятие")
        val copies = ui.onNodeWithText("Копии")
        assertTrue(copies.fetchSemanticsNode().boundsInRoot.top >= create.fetchSemanticsNode().boundsInRoot.bottom)
        create.performClick()
        val device = androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        val confirm = androidx.test.uiautomator.By.res("android", "button1")
        fun pick() {
            ui.onNodeWithText("Дата игры · ", substring = true).performClick()
            requireNotNull(device.wait(androidx.test.uiautomator.Until.findObject(confirm),5000)).click()
        }
        pick()
        val date = displayDate(today())
        val field = ui.onNode(hasText("Название") and hasSetTextAction())
        field.assert(hasText(date))
        field.performTextReplacement("Финал $date")
        pick()
        field.assert(hasText("Финал $date"))
        ui.onNodeWithText("Создать").performClick()
        ui.waitUntil { runBlocking { db.allEvents().singleOrNull()?.title == "Финал $date" } }
        assertEquals(today(),db.allEvents().single().gameDate)
    }

    @Test fun csvWordAndConflictChoices() = runBlocking {
        val file = "\uFEFFИмя;Группа;Фамилия\r\nТест;001;\"А, Б\"\r\nТест;;А\r\n"
        val csv = parseRoster(file.byteInputStream())
        assertEquals("А, Б",csv.first().surname)
        assertEquals("",csv.last().group)
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>1 игра</w:t><w:br/><w:t>Тестов Лев 001</w:t><w:br/><w:t>2 игра</w:t><w:br/><w:t>Тестов Лев</w:t><w:br/><w:t>Группа ИС-24</w:t></w:r></w:p></w:body></w:document>"""
        val zipped = ByteArrayOutputStream()
        ZipOutputStream(zipped).use { it.putNextEntry(ZipEntry("word/document.xml")); it.write(xml.toByteArray()); it.closeEntry() }
        val word = parseRoster(zipped.toByteArray().inputStream())
        assertEquals(listOf(1,2),word.map { it.section })
        assertEquals("ИС-24",word.last().group)
        assertTrue(word.last().review)
        val report = ByteArrayOutputStream()
        WordReport.write(report,"Вымышленная игра",listOf(listOf("Пример","Нина","001")))
        val exported = parseRoster(report.toByteArray().inputStream()).single()
        assertEquals(listOf("Пример","Нина","001"),listOf(exported.surname,exported.name,exported.group))
        val event = db.insert(Event("Тест"))
        val known = db.insertFan(Fan.from("Тестов","Лев","001"))
        db.addVisit(Visit(event,known))
        val rows = listOf(row(" тестов ","ЛЕВ","001"),row("Тестов","Лев",""),row("Тестов","Лев","002"),
            row("Новый","Ян",""),row("ТЕСТОВ","Лев","003"),row("НОВЫЙ","Ян",""))
        val preview = db.preview(event,rows,emptyMap())
        assertEquals(3,preview.entries.count { it.target == null })
        assertTrue(preview.entries.first().already)
        assertEquals(1,db.allFans().size)
        val choices = mapOf(1 to known, 2 to CREATE, 4 to SKIP)
        val plan = db.preview(event,rows,choices)
        assertTrue(plan.ready)
        assertEquals(2,plan.cards)
        assertEquals(2,plan.marks)
        db.applyImport(event,rows,choices,plan)
        val repeat = db.preview(event,rows,mapOf(4 to SKIP))
        assertEquals(0,repeat.cards)
        assertEquals(0,repeat.marks)
        db.applyImport(event,rows,mapOf(4 to SKIP),repeat)
        assertEquals(3,db.snapshot(event).size)
        val other = db.insert(Event("Следующая"))
        val noGroup = listOf(row("Новый","Ян",""))
        assertFalse(db.preview(other,noGroup,emptyMap()).ready)
        val create = mapOf(0 to CREATE)
        db.applyImport(other,noGroup,create,db.preview(other,noGroup,create))
        assertEquals(2,db.allFans().count { it.surname == "Новый" })
        assertEquals(0,db.preview(other,noGroup,emptyMap()).marks)
        val corrected = word.last().copy(surname="Исправленный",review=false)
        val correctedRows = listOf(corrected)
        db.applyImport(other,correctedRows,emptyMap(),db.preview(other,correctedRows,emptyMap()))
        val reread = db.preview(other,listOf(word.last()),emptyMap())
        assertTrue(reread.ready)
        assertEquals(0,reread.cards)
        assertEquals(0,reread.marks)
    }

    @Test fun upgradeFromVersionThree() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val filename = "upgrade-${java.util.UUID.randomUUID()}.db"
        val old = context.openOrCreateDatabase(filename,Context.MODE_PRIVATE,null)
        old.use {
            it.execSQL("CREATE TABLE events (title TEXT NOT NULL,id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,gameDate TEXT)")
            it.execSQL("CREATE TABLE fans (surname TEXT NOT NULL,name TEXT NOT NULL,groupCode TEXT NOT NULL,identityKey TEXT NOT NULL,id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
            it.execSQL("CREATE UNIQUE INDEX index_fans_identityKey ON fans(identityKey)")
            it.execSQL("CREATE TABLE visits(eventId INTEGER NOT NULL,fanId INTEGER NOT NULL,id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,FOREIGN KEY(eventId) REFERENCES events(id) ON DELETE CASCADE,FOREIGN KEY(fanId) REFERENCES fans(id) ON DELETE CASCADE)")
            it.execSQL("CREATE UNIQUE INDEX index_visits_eventId_fanId ON visits(eventId,fanId)")
            it.execSQL("CREATE INDEX index_visits_fanId ON visits(fanId)")
            it.execSQL("CREATE TABLE imports(batch TEXT NOT NULL PRIMARY KEY)")
            it.execSQL("INSERT INTO events VALUES ('Старая игра',81,'2026-02-01')")
            it.execSQL("INSERT INTO fans VALUES ('Пример','Тест','001',?,51)",arrayOf(Fan.from("Пример","Тест","001").identityKey))
            it.execSQL("INSERT INTO visits VALUES (81,51,61)")
            it.version = 3
        }
        val updated = AttendanceDatabase.builder(context,filename).build()
        try {
            assertEquals(61L,updated.records().snapshot(81).single().id)
            assertEquals("001",updated.records().allFans().single().groupCode)
            assertEquals("2026-02-01",updated.records().history(51).first().single().gameDate)
        } finally { updated.close(); context.deleteDatabase(filename) }
    }

    @Test fun backupHistoryValidationAndRollback() = runBlocking {
        val older = db.insert(Event("Первая",gameDate="2026-01-02"))
        val newer = db.insert(Event("Вторая",gameDate="2026-12-01"))
        val rows = listOf(row("Пример","Лев",""))
        db.applyImport(older,rows,emptyMap(),db.preview(older,rows,emptyMap()))
        val fan = db.allFans().single()
        db.addVisit(Visit(newer,fan.id))
        val original = db.backup()
        val out = ByteArrayOutputStream()
        original.write(out)
        val bytes = out.toByteArray()
        db.clearFans()
        db.clearEvents()
        db.restore(Backup.read(bytes.inputStream()))
        assertEquals(original,db.backup())
        assertEquals(listOf(newer,older),db.history(fan.id).first().map { it.id })
        val bad = original.copy(visits=listOf(Visit(older,9999,1)))
        val invalid = ByteArrayOutputStream()
        bad.write(invalid)
        assertTrue(runCatching { db.restore(Backup.read(invalid.toByteArray().inputStream())) }.isFailure)
        assertTrue(runCatching { db.restore(Backup.read(bytes.copyOf(bytes.size-3).inputStream())) }.isFailure)
        assertEquals(original,db.backup())
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER test_fail BEFORE INSERT ON visits BEGIN SELECT RAISE(ABORT,'test error'); END")
        assertTrue(runCatching { db.restore(original) }.isFailure)
        assertEquals(original,db.backup())
    }

    @Test fun previewOnScreen() = runBlocking {
        val id = db.insert(Event("Тест импорта"))
        val rows = listOf(row("Пример","Ада","001"))
        ui.runOnUiThread { ui.activity.setContent {
            Box(Modifier.fillMaxSize()) { AttendanceTheme { _, _ -> ImportPreview(db,id,"Тест импорта",rows,{},{}) } }
        } }
        try { see("Новых карточек: 1 · Новых отметок: 1") }
        catch (e: Throwable) { throw AssertionError(ui.onAllNodes(hasText("",substring=true)).printToString(),e) }
        assertTrue(db.allFans().isEmpty())
        ui.onNodeWithText("Подтвердить импорт").performClick()
        ui.waitUntil { runBlocking { db.snapshot(id).size == 1 } }
    }

    @Test fun fileActionsAndRestoreConfirmation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val copy = java.io.File.createTempFile("test-copy-", ".json",context.cacheDir)
        val csv = java.io.File.createTempFile("test-game-", ".csv",context.cacheDir)
        csv.writeText("Фамилия,Имя,Группа\nВымышленный,Тест,001")
        var pickerFile = csv
        // Supply a local URI at the picker boundary; use the production file and database code.
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I,O> onLaunch(requestCode: Int, contract: ActivityResultContract<I,O>, input: I, options: ActivityOptionsCompat?) {
                    val data = android.content.Intent().setData(android.net.Uri.fromFile(pickerFile))
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        dispatchResult(requestCode,android.app.Activity.RESULT_OK,data)
                    }
                }
            }
        }
        val id = db.insert(Event("Тест файла",gameDate="2026-04-03"))
        try {
            ui.runOnUiThread { ui.activity.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { Attendance(db) }
            } }
            see("Тест файла")
            ui.onNodeWithText("Тест файла").performClick()
            ui.onNodeWithText("Импорт списка").performClick()
            see("Новых карточек: 1 · Новых отметок: 1")
            ui.onNodeWithText("Подтвердить импорт").performClick()
            ui.waitUntil { runBlocking { db.snapshot(id).size == 1 } }
            ui.onNodeWithText("Импорт списка").performClick()
            see("Уже отмечен на этой игре")
            ui.onNodeWithText("Подтвердить импорт").performClick()
            see("Назад")
            ui.onNodeWithText("Назад").performClick()
            pickerFile = copy
            fun action(text: String) {
                ui.onNodeWithText("Копии").performClick()
                ui.onNodeWithText(text).performClick()
            }
            action("Сохранить резервную копию")
            ui.waitUntil { runCatching { copy.inputStream().use(Backup::read).visits.size == 1 }.getOrDefault(false) }
            val saved = db.backup()
            db.clearEvents()
            action("Восстановить из копии")
            see("Восстановить из копии?")
            ui.onNodeWithText("Отмена").performClick()
            assertTrue(db.allEvents().isEmpty())
            action("Восстановить из копии")
            see("Восстановить из копии?")
            ui.onNodeWithText("Восстановить").performClick()
            ui.waitUntil { runBlocking { db.backup() == saved } }
        } finally { copy.delete(); csv.delete() }
    }

    @Test fun formHistoryCorrectionAndRemoval() = runBlocking {
        val first = db.insert(Event("Первая игра",gameDate="2026-01-02"))
        val other = db.insert(Event("Вторая игра",gameDate="2026-01-03"))
        val known = db.insertFan(Fan.from("Условный","Лев","ГР-001"))
        db.addVisit(Visit(other,known))
        ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
        see("developed by teplovoooz")
        ui.onNodeWithText("Первая игра").performClick()
        fun field(label: String) = ui.onNode(hasText(label) and hasSetTextAction())
        for ((key,value) in listOf("Фамилия" to "лОв","Имя" to "лЕ","Группа" to "001")) {
            field(key).performClick()
            field(key).performTextReplacement(value)
            see("Условный Лев · ГР-001")
            ui.onNodeWithText("Условный Лев · ГР-001").performClick()
        }
        ui.onNodeWithText("Добавить").performClick()
        ui.waitUntil { runBlocking { db.snapshot(first).size == 1 } }
        fun actions() {
            ui.runOnIdle {
                val activity = ui.activity
                activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
            }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            ui.onNodeWithText("Действия").performClick()
        }
        actions()
        ui.onNodeWithText("Исправить данные болельщика").performClick()
        see("Посещено игр: 2")
        ui.onNode(hasText("Имя") and hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Леон")
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil { runBlocking { db.snapshot(other).single().name == "Леон" } }
        ui.waitUntil { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        actions()
        ui.onNodeWithText("Удалить").performClick()
        ui.onNode(hasText("Удалить") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil { runBlocking { db.snapshot(first).isEmpty() } }
        ui.waitUntil { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        assertEquals(known,db.snapshot(other).single().fanId)
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        field("Фамилия").performTextInput("Усл")
        see("Условный Леон · ГР-001")
        field("Фамилия").performTextReplacement("Другой")
        field("Имя").performTextInput("Ян")
        ui.onNodeWithText("Добавить").performClick()
        ui.waitUntil { runBlocking { db.snapshot(first).size == 1 } }
        assertEquals("",db.snapshot(first).single().groupCode)
        assertEquals("Другой",db.snapshot(first).single().surname)
    }
}
