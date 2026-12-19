package com.shroudlabs.shroud.engine.preview

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * The wrapped app's Context in `:preview`: its files, caches, databases and preferences live in
 * the project's own folder instead of Shroud's, so two projects never see each other's data and
 * the app doesn't land in Shroud's `files/` by accident. Not a security boundary (same UID).
 */
internal class ProjectContext(
    base: Context,
    private val root: File,
    private val prefsPrefix: String,
) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun getDataDir(): File = root.also { it.mkdirs() }

    override fun getFilesDir(): File = dir("files")

    override fun getCacheDir(): File = dir("cache")

    override fun getCodeCacheDir(): File = dir("code_cache")

    override fun getNoBackupFilesDir(): File = dir("no_backup")

    override fun getDir(name: String, mode: Int): File = dir("app_$name")

    override fun getFileStreamPath(name: String): File = File(filesDir, name)

    override fun openFileInput(name: String): FileInputStream = FileInputStream(getFileStreamPath(name))

    override fun openFileOutput(name: String, mode: Int): FileOutputStream =
        FileOutputStream(getFileStreamPath(name), mode and MODE_APPEND != 0)

    override fun deleteFile(name: String): Boolean = getFileStreamPath(name).delete()

    override fun fileList(): Array<String> = filesDir.list() ?: emptyArray()

    override fun getDatabasePath(name: String): File = File(dir("databases"), name)

    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
        SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)

    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
        errorHandler: DatabaseErrorHandler?,
    ): SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)

    override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))

    override fun databaseList(): Array<String> = dir("databases").list() ?: emptyArray()

    // SharedPreferences files are placed by the base ContextImpl; a name prefix keeps projects apart.
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        super.getSharedPreferences("$prefsPrefix$name", mode)

    override fun deleteSharedPreferences(name: String?): Boolean = super.deleteSharedPreferences("$prefsPrefix$name")

    private fun dir(name: String): File = File(root, name).also { it.mkdirs() }
}
