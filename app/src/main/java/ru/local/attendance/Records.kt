package ru.local.attendance

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.util.Locale

@Entity(tableName = "events")
data class Event(val title: String, @PrimaryKey(autoGenerate = true) val id: Long = 0, val gameDate: String? = null)

private val whitespace = Regex("[\\s\\p{Z}]+")
fun tidy(value: String) = value.replace(whitespace, " ").trim()
fun normalized(value: String) = tidy(value).lowercase(Locale.ROOT)
private fun identity(surname: String, name: String, group: String) =
    listOf(surname, name, group).joinToString("") { normalized(it).let { part -> "${part.length}:$part" } }

@Entity(tableName = "fans", indices = [Index("identityKey", unique = true)])
data class Fan(val surname: String, val name: String, val groupCode: String, val identityKey: String,
    @PrimaryKey(autoGenerate = true) val id: Long = 0) {
    companion object {
        fun from(s: String, n: String, g: String): Fan {
            val surname = tidy(s)
            val name = tidy(n)
            val group = tidy(g)
            return Fan(surname,name,group,identity(surname,name,group))
        }
    }
}

@Entity(tableName = "visits", indices = [Index(value = ["eventId","fanId"], unique = true), Index("fanId")],
    foreignKeys = [ForeignKey(entity = Event::class, parentColumns = ["id"], childColumns = ["eventId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Fan::class, parentColumns = ["id"], childColumns = ["fanId"], onDelete = ForeignKey.CASCADE)])
data class Visit(val eventId: Long, val fanId: Long, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "imports")
data class CompletedImport(@PrimaryKey val batch: String)

data class Person(val eventId: Long, val surname: String, val name: String, val groupCode: String,
    val id: Long = 0, val fanId: Long = 0)

private const val listPeople = "SELECT v.eventId, f.surname, f.name, f.groupCode, v.id, f.id AS fanId FROM visits v JOIN fans f ON f.id=v.fanId WHERE v.eventId=:eventId ORDER BY v.id"

@Dao
abstract class Records {
    @Query("SELECT * FROM events ORDER BY gameDate DESC, id DESC") abstract fun events(): Flow<List<Event>>
    @Query(listPeople) abstract fun people(eventId: Long): Flow<List<Person>>
    @Query(listPeople) abstract suspend fun snapshot(eventId: Long): List<Person>
    @Query("SELECT * FROM fans ORDER BY identityKey") abstract fun fans(): Flow<List<Fan>>
    @Insert abstract suspend fun insert(event: Event): Long
    @Delete abstract suspend fun deleteEvent(event: Event)
    @Delete abstract suspend fun deleteFan(fan: Fan)
    @Update(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun updateFan(fan: Fan): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun addFan(fan: Fan): Long
    @Query("SELECT id FROM fans WHERE identityKey=:key") abstract suspend fun findFan(key: String): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun addVisit(visit: Visit): Long
    @Query("DELETE FROM visits WHERE id=:id") abstract suspend fun deleteVisit(id: Long)
    @Query("UPDATE OR IGNORE visits SET fanId=:fanId WHERE id=:id") abstract suspend fun relink(id: Long, fanId: Long): Int

    private suspend fun resolve(p: Person): Long {
        if (p.fanId != 0L) return p.fanId
        val fan = Fan.from(p.surname, p.name, p.groupCode)
        val inserted = addFan(fan)
        return if (inserted == -1L) findFan(fan.identityKey) else inserted
    }
    @Transaction open suspend fun insert(person: Person): Long = addVisit(Visit(person.eventId, resolve(person)))
    @Transaction open suspend fun update(person: Person): Boolean = relink(person.id, resolve(person)) == 1
    suspend fun delete(person: Person) = deleteVisit(person.id)
}

@Database(entities = [Event::class, Fan::class, Visit::class, CompletedImport::class], version = 3, exportSchema = false)
abstract class AttendanceDatabase : RoomDatabase() {
    abstract fun records(): Records
    companion object {
        @Volatile private var instance: AttendanceDatabase? = null
        fun open(context: Context): AttendanceDatabase = instance ?: synchronized(this) {
            instance ?: builder(context.applicationContext, "attendance.db").build().also { instance = it }
        }
        fun builder(context: Context, filename: String) =
            Room.databaseBuilder(context, AttendanceDatabase::class.java, filename)
                .addMigrations(object : Migration(1,2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE fans (surname TEXT NOT NULL, name TEXT NOT NULL, groupCode TEXT NOT NULL, identityKey TEXT NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX index_fans_identityKey ON fans(identityKey)")
                        db.execSQL("CREATE TABLE visits (eventId INTEGER NOT NULL, fanId INTEGER NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, FOREIGN KEY(eventId) REFERENCES events(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(fanId) REFERENCES fans(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE UNIQUE INDEX index_visits_eventId_fanId ON visits(eventId,fanId)")
                        db.execSQL("CREATE INDEX index_visits_fanId ON visits(fanId)")
                        db.execSQL("CREATE TABLE imports (batch TEXT NOT NULL PRIMARY KEY)")
                        db.query("SELECT * FROM people ORDER BY id").use { rows ->
                            while (rows.moveToNext()) {
                                fun value(field: String) = rows.getString(rows.getColumnIndexOrThrow(field))
                                val fan = ensureFan(db, value("surname"), value("name"), value("groupCode"))
                                db.execSQL("INSERT OR IGNORE INTO visits(id,eventId,fanId) VALUES(?,?,?)",
                                    arrayOf(value("id"), value("eventId"), fan))
                            }
                        }
                        db.execSQL("DROP TABLE people")
                    }
                }, object : Migration(2,3) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE events ADD COLUMN gameDate TEXT")
                        dateExistingGames(db)
                    }
                })
    }
}

private fun dateExistingGames(db: SupportSQLiteDatabase) {
    // The undated-year October/November roster titles belong to the 2026 import.
    db.query("SELECT id,title FROM events WHERE gameDate IS NULL").use { rows ->
        while (rows.moveToNext()) {
            val date = dateFromTitle(rows.getString(1), "2026") ?: continue
            db.execSQL("UPDATE events SET gameDate=? WHERE id=?", arrayOf(date, rows.getLong(0)))
        }
    }
}

private fun ensureFan(db: SupportSQLiteDatabase, s: String, n: String, g: String): Long {
    val fan = Fan.from(s,n,g)
    db.execSQL("INSERT OR IGNORE INTO fans(surname,name,groupCode,identityKey) VALUES(?,?,?,?)",
        arrayOf(fan.surname,fan.name,fan.groupCode,fan.identityKey))
    return db.query("SELECT id FROM fans WHERE identityKey=?", arrayOf(fan.identityKey)).use {
        check(it.moveToFirst()); it.getLong(0)
    }
}
