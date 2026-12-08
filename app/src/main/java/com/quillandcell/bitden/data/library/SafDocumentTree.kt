package com.quillandcell.bitden.data.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream

/**
 * A folder the user picked with the system folder picker (Storage Access Framework).
 * Queries DocumentsContract directly: much faster than DocumentFile for big libraries.
 * No storage permission is involved; access comes from the persisted tree grant.
 */
class SafDocumentTree(private val resolver: ContentResolver, private val treeUri: Uri) : DocumentTree {

    override val rootUri: String =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)).toString()

    override fun listChildren(dirUri: String): List<DocEntry> {
        val parentId = DocumentsContract.getDocumentId(Uri.parse(dirUri))
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val cursor = try {
            resolver.query(childrenUri, PROJECTION, null, null, null)
        } catch (e: SecurityException) {
            throw IOException("No permission for this folder any more", e)
        } catch (e: RuntimeException) {
            throw IOException("Couldn't read this folder", e)
        } ?: throw IOException("Couldn't read this folder")

        return cursor.use { c ->
            val out = ArrayList<DocEntry>(c.count)
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                out += DocEntry(
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString(),
                    name = name,
                    isDirectory = c.getString(2) == Document.MIME_TYPE_DIR,
                    size = if (c.isNull(3)) 0 else c.getLong(3),
                    lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                )
            }
            out
        }
    }

    override fun open(fileUri: String): InputStream = try {
        resolver.openInputStream(Uri.parse(fileUri)) ?: throw IOException("Couldn't open file")
    } catch (e: SecurityException) {
        throw IOException("No permission for this file any more", e)
    }

    private companion object {
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}
