package ru.local.attendance

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.view.inputmethod.InputMethodManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AttendanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun markEditAndReopenEvent() {
        val eventName = "День науки " + UUID.randomUUID().toString().take(8)
        fun see(text: String) {
            ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        }
        ui.onNodeWithText("Создать мероприятие").performClick()
        ui.onNodeWithText("Название").performTextInput(eventName)
        ui.onNodeWithText("Создать").performClick()
        see("Фамилия")
        ui.onNodeWithText("Фамилия").performTextInput("Ёлкина")
        ui.onNodeWithText("Имя").performTextInput("Алёна")
        ui.onNodeWithText("Добавить").assertIsEnabled()
        ui.onNodeWithText("Группа").performTextInput("001")
        ui.onNodeWithText("Добавить").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("Фамилия") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Добавить").assertIsNotEnabled()
        ui.runOnIdle {
            val activity = ui.activity
            activity.getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        see("Ёлкина Алёна")
        ui.onNodeWithText("Действия").performScrollTo().performClick()
        ui.onNodeWithText("Исправить данные болельщика").performClick()
        ui.onNode(hasText("001") and hasSetTextAction()).performTextReplacement("ИС-24")
        ui.onNodeWithText("Сохранить").performClick()
        see("Группа ИС-24")
        ui.onNodeWithText("Назад").performClick()
        ui.activityRule.scenario.recreate()
        see(eventName)
        ui.onNodeWithText(eventName).performClick()
        see("Ёлкина Алёна")
        ui.onNodeWithText("Группа ИС-24").assertExists()
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (InstrumentationRegistry.getArguments().getString("restartCheck") == "true") {
            context.getSharedPreferences("attendance-test", Context.MODE_PRIVATE).edit()
                .putString("event", eventName).commit()
        } else removeTestEvent(context, eventName)
    }

    @Test fun listAfterProcessRestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("attendance-test", Context.MODE_PRIVATE)
        val title = prefs.getString("event", null)
        org.junit.Assume.assumeTrue(title != null)
        ui.waitUntil(10000) { ui.onAllNodesWithText(title!!).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(title!!).performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Ёлкина Алёна").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Группа ИС-24").assertExists()
        val filename = InstrumentationRegistry.getArguments().getString("exportFile")
        if (filename != null) {
            ui.onNodeWithText("Экспорт в Word").performClick()
            ui.onNode(hasSetTextAction() and hasText(title)).performTextReplacement(filename)
            ui.onNodeWithText("Выбрать папку").performClick()
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val button = device.wait(Until.findObject(By.res("android", "button1")), 10000)
            requireNotNull(button) { "Не найдена кнопка сохранения Android" }.click()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Файл Word сохранён").fetchSemanticsNodes().isNotEmpty() }
        }
        removeTestEvent(context, title)
        prefs.edit().remove("event").commit()
    }

    private fun removeTestEvent(context: Context, title: String) {
        AttendanceDatabase.open(context).openHelper.writableDatabase
            .execSQL("DELETE FROM events WHERE title = ?", arrayOf(title))
    }

    @Test fun databaseSurvivesFreshConnection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-" + UUID.randomUUID() + ".db"
        fun open() = Room.databaseBuilder(context, AttendanceDatabase::class.java, dbName).build()
        val database = open()
        val records = database.records()
        val event = records.insert(Event("Форум"))
        val other = records.insert(Event("Семинар"))
        val person = Person(event, "Семёнов", "Пётр", "001")
        val id = records.insert(person)
        records.insert(Person(event, "Андреева", "Анна", "ИС-24"))
        records.insert(Person(other, "Орлов", "Лев", "003"))
        val savedCard = records.snapshot(event).first { it.id == id }
        records.updateFan(Fan.from(person.surname,"Павел",person.groupCode).copy(id = savedCard.fanId))
        database.close()
        val reopened = open()
        try {
            val saved = reopened.records().snapshot(event)
            assertEquals(listOf("Павел", "Анна"), saved.map { it.name })
            assertEquals(listOf("001", "ИС-24"), saved.map { it.groupCode })
            reopened.records().delete(saved.first())
            assertEquals(1, reopened.records().snapshot(event).size)
            assertEquals("Лев", reopened.records().snapshot(other).single().name)
        } finally { reopened.close(); context.deleteDatabase(dbName) }
    }
}
