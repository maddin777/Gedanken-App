package de.martin.gedanken.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import de.martin.gedanken.R
import java.time.Instant

@Database(entities = [Thought::class], version = 2)
@TypeConverters(InstantConverter::class)
abstract class ThoughtDatabase : RoomDatabase() {
    abstract fun thoughts(): ThoughtDao

    companion object {
        const val FILE = "gedanken.db"

        /**
         * Bewusst ohne fallbackToDestructiveMigration: Fehlt später eine Migration, soll die App laut scheitern
         * und nicht still alle Gedanken löschen. Aus demselben Grund [KeepDamagedFile].
         */
        fun open(context: Context): ThoughtDatabase =
            Room.databaseBuilder(context.applicationContext, ThoughtDatabase::class.java, FILE)
                .openHelperFactory(KeepDamagedFile(context.getString(R.string.list_damaged)))
                .addMigrations(AddStartedAt)
                .build()
    }
}

private object AddStartedAt : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE thought ADD COLUMN startedAt INTEGER")
}

/** Zeitpunkte liegen als Epochen-Millisekunden in der Datenbank, unabhängig von Zeitzone und Zeitumstellung. */
class InstantConverter {
    @TypeConverter
    fun toMillis(instant: Instant?): Long? = instant?.toEpochMilli()

    @TypeConverter
    fun toInstant(millis: Long?): Instant? = millis?.let(Instant::ofEpochMilli)
}
