package de.martin.gedanken.data

import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File

/**
 * Android löscht eine beschädigte Datenbankdatei und beginnt still mit einer leeren. Hier wird sie stattdessen
 * beiseitegelegt, und in der neuen Liste steht [note] als Eintrag.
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
        override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)

        override fun onCreate(db: SupportSQLiteDatabase) {
            room.onCreate(db)
            val file = File(db.path ?: return)
            val damaged = file.parentFile?.list { _, name -> name.startsWith(file.name + DAMAGED) }
            if (damaged.isNullOrEmpty()) return
            db.execSQL("INSERT INTO thought (text, createdAt) VALUES (?, ?)", arrayOf<Any>(note, System.currentTimeMillis()))
        }

        override fun onCorruption(db: SupportSQLiteDatabase) {
            val path = db.path
            Log.e("Gedanken", "Datenbank beschädigt, wird beiseitegelegt")
            if (db.isOpen) db.close()
            if (path == null) return
            val suffix = DAMAGED + System.currentTimeMillis()
            listOf("", "-wal", "-shm", "-journal").forEach { part ->
                val file = File(path + part)
                if (file.exists() && !file.renameTo(File(path + suffix + part))) {
                    Log.e("Gedanken", "Beiseitelegen gescheitert: ${file.name}")
                }
            }
        }
    }

    private companion object {
        const val DAMAGED = ".beschaedigt-"
    }
}
