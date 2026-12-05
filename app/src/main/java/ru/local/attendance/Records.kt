package ru.local.attendance

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "events")
data class Event(val title: String, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "people", indices = [Index("eventId")],
    foreignKeys = [ForeignKey(entity = Event::class, parentColumns = ["id"],
        childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)])
data class Person(val eventId: Long, val surname: String, val name: String, val groupCode: String,
    @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Dao
interface Records {
    @Query("SELECT * FROM events ORDER BY id DESC") fun events(): Flow<List<Event>>
    @Query("SELECT * FROM people WHERE eventId = :eventId ORDER BY id") fun people(eventId: Long): Flow<List<Person>>
    @Query("SELECT * FROM people WHERE eventId = :eventId ORDER BY id") suspend fun snapshot(eventId: Long): List<Person>
    @Insert suspend fun insert(event: Event): Long
    @Insert suspend fun insert(person: Person): Long
    @Update suspend fun update(person: Person)
    @Delete suspend fun delete(person: Person)
}

@Database(entities = [Event::class, Person::class], version = 1, exportSchema = false)
abstract class AttendanceDatabase : RoomDatabase() {
    abstract fun records(): Records
    companion object {
        @Volatile private var instance: AttendanceDatabase? = null
        fun open(context: Context): AttendanceDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AttendanceDatabase::class.java,
                "attendance.db").build().also { instance = it }
        }
    }
}
