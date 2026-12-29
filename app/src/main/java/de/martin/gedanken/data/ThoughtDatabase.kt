package de.martin.gedanken.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import java.time.Instant

@Database(entities = [Thought::class], version = 1)
@TypeConverters(InstantConverter::class)
abstract class ThoughtDatabase : RoomDatabase() {
    abstract fun thoughts(): ThoughtDao

    companion object {
        /**
         * Bewusst ohne fallbackToDestructiveMigration: Fehlt später eine Migration, soll die App laut scheitern
         * und nicht still alle Gedanken löschen.
         */
        fun open(context: Context): ThoughtDatabase =
            Room.databaseBuilder(context.applicationContext, ThoughtDatabase::class.java, "gedanken.db").build()
    }
}

/** Zeitpunkte liegen als Epochen-Millisekunden in der Datenbank, unabhängig von Zeitzone und Zeitumstellung. */
class InstantConverter {
    @TypeConverter
    fun toMillis(instant: Instant?): Long? = instant?.toEpochMilli()

    @TypeConverter
    fun toInstant(millis: Long?): Instant? = millis?.let(Instant::ofEpochMilli)
}
