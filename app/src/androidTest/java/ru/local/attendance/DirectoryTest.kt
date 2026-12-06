package ru.local.attendance

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DirectoryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun manageDirectoryAndDeleteEvent() = runBlocking {
        val db = AttendanceDatabase.open(ui.activity.applicationContext).records()
        val unique = UUID.randomUUID().toString()
        val card = Fan.from("Тест-$unique","Лев","001")
        val fanId = db.addFan(card)
        val first = Event("Матч A $unique", gameDate = "9999-12-30")
        val second = Event("Матч Б $unique", gameDate = "9999-12-31")
        val firstId = db.insert(first)
        val secondId = db.insert(second)
        try {
            db.addVisit(Visit(firstId,fanId))
            db.addVisit(Visit(secondId,fanId))
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            ui.waitUntil(10000) { ui.onAllNodesWithTag("delete-event-$secondId").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("delete-event-$secondId").performClick()
            ui.onNodeWithText("Отмена").performClick()
            assertEquals(1,db.snapshot(secondId).size)
            ui.onNodeWithTag("delete-event-$secondId").performClick()
            fun confirm() = ui.onNode(hasText("Удалить") and hasAnyAncestor(isDialog())).performClick()
            confirm()
            ui.waitUntil { runBlocking { db.events().first().none { it.id == secondId } } }
            assertTrue(db.snapshot(secondId).isEmpty())
            assertEquals(1,db.snapshot(firstId).size)
            ui.onNodeWithText("База").performClick()
            ui.onNodeWithText("Фамилия, имя или группа").performTextInput(unique)
            ui.onNodeWithText("${card.surname} Лев").performClick()
            ui.onNodeWithText("Имя").performTextReplacement("Иван")
            ui.onNodeWithText("Сохранить").performClick()
            ui.waitUntil { runBlocking { db.snapshot(firstId).single().name == "Иван" } }
            ui.onNodeWithText("${card.surname} Иван").performClick()
            ui.onNodeWithText("Удалить из базы").performClick()
            confirm()
            ui.waitUntil { runBlocking { db.fans().first().none { it.id == fanId } } }
            assertTrue(db.snapshot(firstId).isEmpty())
            assertTrue(db.events().first().any { it.id == firstId })
        } finally {
            db.deleteFan(card.copy(id = fanId))
            db.deleteEvent(first.copy(id = firstId))
            db.deleteEvent(second.copy(id = secondId))
        }
    }
}
