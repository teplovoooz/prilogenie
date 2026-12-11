package ru.local.attendance

import android.content.Context
import androidx.activity.compose.setContent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
    @After fun close() {
        ui.activityRule.scenario.close()
        database.close()
    }
    private fun row(s: String, n: String, g: String) = SourceRow(s,n,g,"$s $n $g")
    private fun see(text: String) = ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun switchLanguageKeepsFanData() = runBlocking {
        val saved = ui.activity.interfaceLanguage()
        val before = Fan.from("Синтетический", "Пётр", "ИС-001")
        val event = db.insert(Event("Товарищеская игра", gameDate = today()))
        db.addVisit(Visit(event, db.insertFan(before)))
        try {
            ui.onNodeWithContentDescription(ui.activity.getString(R.string.profile)).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.settings)).performClick()
            ui.onNodeWithText("English").performClick()
            see("Settings")
            ui.onNodeWithText("Done").performClick()
            ui.onNodeWithText("Back").performClick()
            see("Today")
            ui.activityRule.scenario.recreate()
            see("Today")
            ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
            see("Товарищеская игра")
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

    @Test fun darkThemeSurvivesRecreation() {
        val prefs = ui.activity.appearancePreferences()
        val previous = prefs.getBoolean("dark_theme",false)
        val label = ui.activity.getString(R.string.dark_theme)
        fun settings() {
            ui.onNodeWithContentDescription(ui.activity.getString(R.string.profile)).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.settings)).performClick()
        }
        try {
            settings()
            ui.onNodeWithContentDescription(label).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.done)).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.back)).performClick()
            ui.activityRule.scenario.recreate()
            settings()
            val toggle = ui.onNodeWithContentDescription(label)
            if (previous) toggle.assertIsOff() else toggle.assertIsOn()
            assertEquals(!previous,prefs.getBoolean("dark_theme",false))
        } finally {
            prefs.edit().putBoolean("dark_theme",previous).commit()
            ui.activityRule.scenario.recreate()
        }
    }

    @Test fun todayDraftMonthAndSameDaySwipe() = runBlocking<Unit> {
        val today = GameDay.parse(today())
        val tomorrow = today.plus(1)
        db.insert(Event("Игра завтра",gameDate = tomorrow.iso))
        ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
        see("В этот день мероприятий нет")
        assertEquals(1,db.allEvents().size)
        ui.onNodeWithText("Название").performTextInput("Первая сегодня")
        ui.onNodeWithText("Фамилия").performTextInput("Тестов")
        ui.onNodeWithText("Имя").performTextInput("Илья")
        ui.onNodeWithText("Добавить").performScrollTo().performClick()
        see("Первая сегодня")
        val created = db.allEvents().single { it.gameDate == today.iso }
        assertEquals("Тестов",db.snapshot(created.id).single().surname)
        ui.onNodeWithText("Ещё игра").performClick()
        val shortDate = today.format("dd.MM",java.util.Locale.ROOT)
        val secondTitle = "$shortDate Вторая сегодня"
        ui.onNodeWithText(shortDate).performClick()
        ui.onNodeWithText(shortDate).performClick()
        ui.onNodeWithText("Название").performTextInput("Вторая сегодня")
        ui.onNodeWithText("Сохранить название").performClick()
        see(secondTitle)
        assertEquals(2,db.allEvents().count { it.gameDate == today.iso })
        ui.onNodeWithText("Игра 1 из 2", substring = true).performClick()
        ui.onNodeWithText("Первая сегодня").performClick()
        ui.onNodeWithText("Первая сегодня").assertIsDisplayed()
        ui.onNodeWithContentDescription("Предыдущая карточка игры").performClick()
        ui.onNodeWithText(secondTitle).assertIsDisplayed()
        ui.onNodeWithTag("game-pager").performTouchInput { swipeLeft() }
        ui.onNodeWithText("Первая сегодня").assertIsDisplayed()
        ui.onNodeWithTag("game-pager").performTouchInput { swipeLeft() }
        ui.onNodeWithText("Игра завтра").assertIsDisplayed()
        ui.onNodeWithText("Сегодня").performClick()
        ui.onNodeWithText(secondTitle).assertIsDisplayed()
        ui.onNodeWithText("Месяц").performClick()
        val game = "${displayDate(tomorrow.iso)} · Игра завтра"
        if (today.monthStart != tomorrow.monthStart) ui.onNodeWithContentDescription("Следующий месяц").performClick()
        ui.onNodeWithText(game).performScrollTo().performClick()
        ui.onNodeWithText("Игра завтра").assertIsDisplayed()
        see("Фамилия")
        val tomorrowCard = ui.onNodeWithText("Игра завтра")
        tomorrowCard.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.onNodeWithText("Фамилия").assertIsNotDisplayed()
        tomorrowCard.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        val surnameFields = ui.onAllNodesWithText("Фамилия")
        assertTrue(surnameFields.fetchSemanticsNodes().indices.any { surnameFields[it].isDisplayed() })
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
        val id = db.insert(Event("Тест файла",gameDate=today()))
        try {
            ui.runOnUiThread { ui.activity.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { Attendance(db) }
            } }
            see("Тест файла")
            ui.onNodeWithText("Импорт списка").performClick()
            see("Новых карточек: 1 · Новых отметок: 1")
            ui.onNodeWithText("Подтвердить импорт").performClick()
            ui.waitUntil { runBlocking { db.snapshot(id).size == 1 } }
            ui.onNodeWithText("Импорт списка").performClick()
            see("Уже отмечен на этой игре")
            ui.onNodeWithText("Подтвердить импорт").performClick()
            see("Копии")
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
        val first = db.insert(Event("Первая игра",gameDate=today()))
        val other = db.insert(Event("Вторая игра",gameDate="2026-01-03"))
        val known = db.insertFan(Fan.from("Условный","Лев","ГР-001"))
        db.addVisit(Visit(other,known))
        ui.runOnUiThread { ui.activity.setContent { Attendance(db) } }
        see("developed by teplovoooz")
        fun field(label: String) = ui.onNode(hasText(label) and hasSetTextAction())
        fun waitForKeyboard(visible: Boolean) = ui.waitUntil(5000) {
            ui.runOnUiThread {
                ViewCompat.getRootWindowInsets(ui.activity.window.decorView)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == visible
            }
        }
        for ((key,value) in listOf("Фамилия" to "лОв","Имя" to "лЕ","Группа" to "001")) {
            field(key).performClick()
            field(key).performTextReplacement(value)
            see("Условный Лев · ГР-001")
            waitForKeyboard(true)
            ui.onNodeWithText("Условный Лев · ГР-001")
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            waitForKeyboard(false)
        }
        ui.onNodeWithText("Добавить").performScrollTo().performClick()
        ui.waitUntil(10000) { runBlocking { db.snapshot(first).size == 1 } }
        assertEquals(known,db.snapshot(first).single().fanId)
        fun actions() {
            ui.runOnIdle {
                val activity = ui.activity
                activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
            }
            ui.onNodeWithTag("attendees").performScrollToIndex(2)
            ui.onNodeWithText("Действия").performClick()
        }
        actions()
        ui.onNodeWithText("Исправить данные болельщика")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        try { see("Посещено игр: 2") }
        catch (e: Throwable) {
            throw AssertionError(ui.onAllNodes(hasText("", substring = true)).printToString(0),e)
        }
        ui.onNode(hasText("Имя") and hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Леон")
        ui.onNodeWithText("Сохранить").performClick()
        ui.waitUntil { runBlocking { db.snapshot(other).single().name == "Леон" } }
        ui.waitUntil { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        actions()
        ui.onNodeWithText("Удалить")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.onNode(hasText("Удалить") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil { runBlocking { db.snapshot(first).isEmpty() } }
        ui.waitUntil { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        assertEquals(known,db.snapshot(other).single().fanId)
        ui.onNodeWithTag("attendees").performScrollToIndex(0)
        field("Фамилия").performTextInput("Усл")
        see("Условный Леон · ГР-001")
        field("Фамилия").performTextReplacement("Другой")
        field("Имя").performTextInput("Ян")
        ui.onNodeWithText("Добавить").performScrollTo().assertIsEnabled()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.waitUntil(10000) { runBlocking { db.snapshot(first).size == 1 } }
        assertEquals("",db.snapshot(first).single().groupCode)
        assertEquals("Другой",db.snapshot(first).single().surname)
    }
}
