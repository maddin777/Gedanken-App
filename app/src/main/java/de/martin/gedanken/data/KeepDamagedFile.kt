package de.martin.gedanken.data

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File

/**
 * Android löscht eine beschädigte Datenbankdatei und beginnt still mit einer leeren. Hier wird sie stattdessen
 * beiseitegelegt, und in der neuen Liste steht [note] als Eintrag. Lässt sich die Datei nicht retten, scheitert das
 * Öffnen laut.
 */
class KeepDamagedFile(private val note: String) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .callback(Keeping(configuration.callback))
                .build(),
        )

    private inner class Keeping(private val room: SupportSQLiteOpenHelper.Callback) :
        SupportSQLiteOpenHelper.Callback(room.version) {

        override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            room.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            room.onDowngrade(db, oldVersion, newVersion)

        /** Bei einer SQLiteException an dieser Stelle löscht androidx.sqlite die Datei, bei anderen Ausnahmen nicht. */
        override fun onOpen(db: SupportSQLiteDatabase) = try {
            room.onOpen(db)
        } catch (e: SQLiteException) {
            throw IllegalStateException("Datenbank lässt sich nicht öffnen", e)
        }

        override fun onCreate(db: SupportSQLiteDatabase) {
            room.onCreate(db)
            val file = File(db.path ?: return)
            val damaged = file.parentFile?.list { _, name -> name.matches(Regex(Regex.escape(file.name + DAMAGED) + "\\d+")) }
            if (damaged.isNullOrEmpty()) return
            db.execSQL("INSERT INTO thought (text, createdAt) VALUES (?, ?)", arrayOf<Any>(note, System.currentTimeMillis()))
        }

        override fun onCorruption(db: SupportSQLiteDatabase) {
            val path = db.path
            Log.e("Gedanken", "Datenbank beschädigt, wird beiseitegelegt")
            if (db.isOpen) db.close()
            if (path == null) return
            val suffix = DAMAGED + System.currentTimeMillis()
            // Die Hauptdatei zuerst: Bleibt sie liegen, müssen auch die Begleitdateien mit den neuesten Einträgen bleiben.
            for (part in listOf("", "-wal", "-shm", "-journal")) {
                val file = File(path + part)
                if (file.exists() && !file.renameTo(File(path + suffix + part))) {
                    Log.e("Gedanken", "Beiseitelegen gescheitert: ${file.name}")
                    if (part.isEmpty()) return
                }
            }
        }
    }

    companion object {
        private const val DAMAGED = ".beschaedigt-"

        /** Wurde [database] nach [since] (Epochen-Millisekunden) beiseitegelegt? */
        fun damagedSince(database: File, since: Long): Boolean =
            database.parentFile?.list().orEmpty().any { name ->
                val time = name.removePrefix(database.name + DAMAGED)
                time != name && (time.toLongOrNull() ?: return@any false) >= since
            }
    }
}
