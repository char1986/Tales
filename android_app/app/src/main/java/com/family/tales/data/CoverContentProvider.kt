package com.family.tales.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only ContentProvider serving cached book covers (filesDir/covers/<bookId>.jpg)
 * so Android system notifications and Tesla Bluetooth AVRCP can safely display artwork.
 */
class CoverContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("CoverContentProvider is read-only")
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        val segment = uri.lastPathSegment ?: throw FileNotFoundException("Missing cover name")
        val safeName = sanitizeName(segment)
        val coverDir = File(ctx.filesDir, COVERS_DIR_NAME)
        val file = File(coverDir, safeName)
        if (!file.canonicalPath.startsWith(coverDir.canonicalPath) || !file.exists()) {
            throw FileNotFoundException("Cover not found: $safeName")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.family.tales.covers"
        const val COVERS_DIR_NAME = "covers"

        fun sanitizeName(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")

        fun coverFileForBook(filesDir: File, bookId: String): File {
            val dir = File(filesDir, COVERS_DIR_NAME).apply { mkdirs() }
            return File(dir, "${sanitizeName(bookId)}.jpg")
        }

        fun buildCoverUri(bookId: String): Uri =
            Uri.parse("content://$AUTHORITY/${sanitizeName(bookId)}.jpg")
    }
}
