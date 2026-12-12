package com.example.service

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.UriPermission
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

object StorageFileManager {

    const val APP_STORAGE_ROOT = "droidlink://call_recordings"
    const val SHARED_FILES_ROOT = "droidlink://shared_files"
    const val MAX_LOCAL_UPLOAD_BYTES = 4 * 1024 * 1024
    const val MAX_RELAY_TRANSFER_BYTES = 2_200_000

    data class FileReadResult(
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
        val bytes: ByteArray
    )

    fun buildExternalStorageInitialUri(): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:"
                )
            } else null
        }.getOrNull()
    }

    fun persistFolderGrant(context: Context, uri: Uri): Result<String> {
        return runCatching {
            val cr = context.contentResolver
            val readWriteFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                cr.takePersistableUriPermission(uri, readWriteFlags)
            } catch (_: SecurityException) {
                cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val label = resolveTreeDisplayName(cr, uri)
            refreshBusFileManagerCount(context)
            ServiceStateBus.addAdminAudit("File Manager folder granted: $label")
            ServiceStateBus.setLastWebEvent("Folder granted: $label")
            label
        }
    }

    fun persistDocumentGrants(context: Context, uris: List<Uri>): Result<Int> {
        return runCatching {
            val cr = context.contentResolver
            val readWriteFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            var added = 0
            uris.forEach { uri ->
                val ok = runCatching {
                    try {
                        cr.takePersistableUriPermission(uri, readWriteFlags)
                    } catch (_: SecurityException) {
                        cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    true
                }.getOrDefault(false)
                if (ok) added++
            }
            refreshBusFileManagerCount(context)
            if (added > 0) {
                ServiceStateBus.addAdminAudit("File Manager shared $added file(s)")
                ServiceStateBus.setLastWebEvent("Shared $added file(s) with File Manager")
            }
            added
        }
    }

    fun revokeFolderGrant(context: Context, rawUri: String): Boolean {
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return false
        val cr = context.contentResolver
        val perm = cr.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return false
        val flags = (if (perm.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
            (if (perm.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        runCatching {
            if (flags != 0) cr.releasePersistableUriPermission(uri, flags)
        }
        refreshBusFileManagerCount(context)
        ServiceStateBus.addAdminAudit("File Manager access removed")
        return true
    }

    fun getGrantedFoldersCount(context: Context): Int {
        return runCatching {
            val persisted = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }
            val trees = persisted.count { DocumentsContract.isTreeUri(it.uri) }
            val docs = persisted.count { !DocumentsContract.isTreeUri(it.uri) }
            trees + if (docs > 0) 1 else 0
        }.getOrDefault(0)
    }

    fun refreshBusFileManagerCount(context: Context): Int {
        val count = getGrantedFoldersCount(context)
        ServiceStateBus.updateFileManagerFoldersCount(count)
        return count
    }

    fun getRootsJson(context: Context): JSONObject {
        val cr = context.contentResolver
        val arr = JSONArray()
        val persisted = cr.persistedUriPermissions.filter { it.isReadPermission }
        val treePerms = persisted.filter { DocumentsContract.isTreeUri(it.uri) }
        val docPerms = persisted.filter { !DocumentsContract.isTreeUri(it.uri) }

        treePerms.forEach { perm ->
            val uri = perm.uri
            val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrDefault("")
            val label = resolveTreeDisplayName(cr, uri)
            arr.put(
                JSONObject().apply {
                    put("treeUri", uri.toString())
                    put("docId", treeDocId)
                    put("name", label)
                    put("type", "SAF_TREE")
                    put("writable", perm.isWritePermission)
                }
            )
        }
        if (docPerms.isNotEmpty()) {
            arr.put(
                JSONObject().apply {
                    put("treeUri", SHARED_FILES_ROOT)
                    put("docId", "")
                    put("name", "Shared Files & Downloads (${docPerms.size})")
                    put("type", "SHARED_DOCS")
                    put("writable", true)
                }
            )
        }
        val totalGranted = treePerms.size + if (docPerms.isNotEmpty()) 1 else 0
        refreshBusFileManagerCount(context)
        return JSONObject().apply {
            put("ok", true)
            put("grantedCount", totalGranted)
            put("grantedTreesCount", treePerms.size)
            put("grantedFilesCount", docPerms.size)
            put("roots", arr)
        }
    }

    fun listChildren(context: Context, treeUriStr: String, docId: String?): JSONObject {
        if (treeUriStr == APP_STORAGE_ROOT || treeUriStr.isBlank()) {
            throw SecurityException("Call recordings are hidden from File Manager — view & play from the Call Recordings tab on Website")
        }
        if (treeUriStr == SHARED_FILES_ROOT) {
            return listSharedDocuments(context)
        }
        val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
            ?: throw SecurityException("Folder permission not granted on phone. Open DroidLink → Grant Folder.")
        val treeUri = perm.uri
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val currentDocId = docId?.takeIf { it.isNotBlank() } ?: rootDocId
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val entries = mutableListOf<JSONObject>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val childId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                val childName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else childId
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                entries.add(
                    JSONObject().apply {
                        put("docId", childId)
                        put("name", childName)
                        put("mimeType", mime)
                        put("isDir", isDir)
                        put("sizeBytes", if (isDir) 0L else size)
                        put("lastModified", lastMod)
                    }
                )
            }
        } ?: throw IllegalStateException("Unable to read folder contents from device")

        entries.sortWith(
            compareByDescending<JSONObject> { it.optBoolean("isDir", false) }
                .thenBy { it.optString("name", "").lowercase() }
        )
        val itemsArr = JSONArray()
        entries.forEach { itemsArr.put(it) }

        val currentName = if (currentDocId == rootDocId) {
            resolveTreeDisplayName(context.contentResolver, treeUri)
        } else {
            resolveDocDisplayName(context.contentResolver, treeUri, currentDocId)
                ?: currentDocId.substringAfterLast('/')
        }

        return JSONObject().apply {
            put("ok", true)
            put("treeUri", treeUri.toString())
            put("rootDocId", rootDocId)
            put("docId", currentDocId)
            put("folderName", currentName)
            put("isRoot", currentDocId == rootDocId)
            put("writable", perm.isWritePermission)
            put("items", itemsArr)
        }
    }

    fun createFolder(context: Context, treeUriStr: String, parentDocId: String?, rawName: String): JSONObject {
        val cleanName = sanitizeFileName(rawName)
            ?: throw IllegalArgumentException("Invalid folder name")
        if (treeUriStr == SHARED_FILES_ROOT) {
            throw IllegalArgumentException("Cannot create subfolders inside Shared Files view; select a granted folder")
        }
        if (treeUriStr == APP_STORAGE_ROOT || treeUriStr.isBlank()) {
            throw SecurityException("Call recordings are hidden from File Manager — select a granted folder")
        }

        val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
            ?: throw SecurityException("Folder permission not granted on phone")
        if (!perm.isWritePermission) {
            throw SecurityException("This folder was granted Read-Only; re-grant with write access")
        }
        val treeUri = perm.uri
        val targetParentId = parentDocId?.takeIf { it.isNotBlank() }
            ?: DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetParentId)
        val created = DocumentsContract.createDocument(
            context.contentResolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            cleanName
        ) ?: throw IllegalStateException("Android provider could not create folder")
        val createdDocId = DocumentsContract.getDocumentId(created)
        return JSONObject().apply {
            put("ok", true)
            put("docId", createdDocId)
            put("name", cleanName)
            put("message", "Folder '$cleanName' created")
        }
    }

    fun deleteDocument(context: Context, treeUriStr: String, docId: String): JSONObject {
        if (docId.isBlank()) {
            throw IllegalArgumentException("Cannot delete root folder")
        }
        if (treeUriStr == SHARED_FILES_ROOT) {
            val revoked = revokeFolderGrant(context, docId)
            if (!revoked) {
                throw IllegalArgumentException("Shared file permission not found")
            }
            return JSONObject().apply {
                put("ok", true)
                put("message", "Removed file from Shared Files access")
            }
        }
        if (treeUriStr == APP_STORAGE_ROOT || treeUriStr.isBlank()) {
            throw SecurityException("Call recordings are hidden from File Manager — manage recordings from the Call Recordings tab")
        }

        val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
            ?: throw SecurityException("Folder permission not granted on phone")
        if (!perm.isWritePermission) {
            throw SecurityException("Folder is Read-Only")
        }
        val rootDocId = DocumentsContract.getTreeDocumentId(perm.uri)
        if (docId == rootDocId) {
            throw IllegalArgumentException("Cannot delete granted root folder")
        }
        val targetUri = DocumentsContract.buildDocumentUriUsingTree(perm.uri, docId)
        val ok = DocumentsContract.deleteDocument(context.contentResolver, targetUri)
        if (!ok) {
            throw IllegalStateException("Android provider rejected delete")
        }
        return JSONObject().apply {
            put("ok", true)
            put("message", "Deleted item")
        }
    }

    fun writeFileBytes(
        context: Context,
        treeUriStr: String,
        parentDocId: String?,
        rawName: String,
        mimeType: String?,
        bytes: ByteArray
    ): JSONObject {
        val cleanName = sanitizeFileName(rawName)
            ?: throw IllegalArgumentException("Invalid file name")
        if (bytes.size > MAX_LOCAL_UPLOAD_BYTES) {
            throw IllegalArgumentException("File too large (max ${MAX_LOCAL_UPLOAD_BYTES / (1024 * 1024)} MB)")
        }
        if (treeUriStr == SHARED_FILES_ROOT) {
            throw IllegalArgumentException("Switch to a granted folder to upload files")
        }

        if (treeUriStr == APP_STORAGE_ROOT || treeUriStr.isBlank()) {
            throw SecurityException("Call recordings are hidden from File Manager — switch to a granted folder")
        }

        val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
            ?: throw SecurityException("Folder permission not granted on phone")
        if (!perm.isWritePermission) {
            throw SecurityException("Folder is Read-Only")
        }
        val treeUri = perm.uri
        val targetParentId = parentDocId?.takeIf { it.isNotBlank() }
            ?: DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetParentId)
        val resolvedMime = resolveMimeType(cleanName, mimeType)
        val created = DocumentsContract.createDocument(
            context.contentResolver,
            parentUri,
            resolvedMime,
            cleanName
        ) ?: throw IllegalStateException("Could not create file on device")

        context.contentResolver.openOutputStream(created, "w")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Could not open output stream for '$cleanName'")

        return JSONObject().apply {
            put("ok", true)
            put("docId", DocumentsContract.getDocumentId(created))
            put("name", cleanName)
            put("sizeBytes", bytes.size)
            put("message", "Uploaded '$cleanName'")
        }
    }

    fun readFileBytes(
        context: Context,
        treeUriStr: String,
        docId: String,
        maxBytes: Int = MAX_LOCAL_UPLOAD_BYTES
    ): FileReadResult {
        if (docId.isBlank()) {
            throw IllegalArgumentException("Missing document ID")
        }
        if (treeUriStr == APP_STORAGE_ROOT || treeUriStr.isBlank()) {
            throw SecurityException("Call recordings are hidden from File Manager — listen or download from the Call Recordings tab on Website")
        }

        val docUri: Uri = if (treeUriStr == SHARED_FILES_ROOT) {
            val perm = context.contentResolver.persistedUriPermissions.firstOrNull {
                it.isReadPermission && !DocumentsContract.isTreeUri(it.uri) && it.uri.toString() == docId
            } ?: throw SecurityException("Shared file permission not granted on phone")
            perm.uri
        } else {
            val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
                ?: throw SecurityException("Folder permission not granted on phone")
            DocumentsContract.buildDocumentUriUsingTree(perm.uri, docId)
        }

        var displayName = docId.substringAfterLast('/')
        var mimeType = context.contentResolver.getType(docUri).orEmpty().ifBlank { "application/octet-stream" }
        var knownSize = -1L

        val projection = arrayOf(
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE
        )
        runCatching {
            context.contentResolver.query(docUri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0 && !c.isNull(nIdx)) displayName = c.getString(nIdx).orEmpty().ifBlank { displayName }
                    if (sIdx >= 0 && !c.isNull(sIdx)) knownSize = c.getLong(sIdx)
                }
            }
        }

        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            throw IllegalArgumentException("Cannot download a folder directly")
        }
        if (knownSize > maxBytes) {
            throw IllegalArgumentException("File exceeds ${maxBytes / (1024 * 1024)} MB remote transfer limit")
        }

        val baos = ByteArrayOutputStream()
        context.contentResolver.openInputStream(docUri)?.use { input ->
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalArgumentException("File exceeds ${maxBytes / (1024 * 1024)} MB remote transfer limit")
                }
                baos.write(buf, 0, n)
            }
        } ?: throw IllegalStateException("Unable to read file stream from device")

        val bytes = baos.toByteArray()
        val finalMime = resolveMimeType(displayName, mimeType)
        return FileReadResult(displayName, finalMime, bytes.size.toLong(), bytes)
    }

    fun openFileOnDevice(context: Context, treeUriStr: String, docId: String): Result<Unit> {
        return runCatching {
            val uri: Uri
            val mime: String
            if (treeUriStr == SHARED_FILES_ROOT) {
                val perm = context.contentResolver.persistedUriPermissions.firstOrNull {
                    it.isReadPermission && !DocumentsContract.isTreeUri(it.uri) && it.uri.toString() == docId
                } ?: throw SecurityException("File access removed")
                uri = perm.uri
                mime = context.contentResolver.getType(uri) ?: "*/*"
            } else if (treeUriStr != APP_STORAGE_ROOT && treeUriStr.isNotBlank()) {
                val perm = findPersistedTreePermission(context.contentResolver, treeUriStr)
                    ?: throw SecurityException("Folder access not granted")
                uri = DocumentsContract.buildDocumentUriUsingTree(perm.uri, docId)
                mime = context.contentResolver.getType(uri) ?: "*/*"
            } else {
                throw SecurityException("Call recordings are hidden from File Manager — view and listen from the Website Call Recordings tab")
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open file").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    fun executeRpcCommand(context: Context, cmd: JSONObject): JSONObject {
        val requestId = cmd.optString("requestId", "")
        val op = cmd.optString("op", "").trim().lowercase()
        val treeUri = cmd.optString("treeUri", "")
        val docId = cmd.optString("docId", "")

        return try {
            val result = when (op) {
                "roots" -> getRootsJson(context)
                "list" -> listChildren(context, treeUri, docId)
                "mkdir" -> createFolder(context, treeUri, docId, cmd.optString("name", ""))
                "delete" -> deleteDocument(context, treeUri, docId)
                "revoke" -> {
                    val ok = revokeFolderGrant(context, treeUri)
                    JSONObject().apply {
                        put("ok", ok)
                        put("message", if (ok) "Folder access disconnected" else "Folder not found")
                    }
                }
                "upload" -> {
                    val b64 = cmd.optString("dataBase64", "")
                    if (b64.isBlank()) throw IllegalArgumentException("Missing upload data")
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    if (bytes.size > MAX_RELAY_TRANSFER_BYTES) {
                        throw IllegalArgumentException("Cloud relay upload limit is 2.1 MB per file (use Local Portal for larger files)")
                    }
                    writeFileBytes(
                        context = context,
                        treeUriStr = treeUri,
                        parentDocId = docId,
                        rawName = cmd.optString("name", ""),
                        mimeType = cmd.optString("mimeType", "").ifBlank { null },
                        bytes = bytes
                    )
                }
                "download" -> {
                    val file = readFileBytes(context, treeUri, docId, MAX_RELAY_TRANSFER_BYTES)
                    JSONObject().apply {
                        put("ok", true)
                        put("name", file.name)
                        put("mimeType", file.mimeType)
                        put("sizeBytes", file.sizeBytes)
                        put("dataBase64", Base64.encodeToString(file.bytes, Base64.NO_WRAP))
                    }
                }
                else -> JSONObject().apply {
                    put("ok", false)
                    put("error", "Unsupported file operation: $op")
                }
            }
            if (requestId.isNotBlank()) result.put("requestId", requestId)
            result
        } catch (e: Exception) {
            JSONObject().apply {
                put("ok", false)
                if (requestId.isNotBlank()) put("requestId", requestId)
                put("error", e.localizedMessage ?: e.javaClass.simpleName)
            }
        }
    }

    fun sanitizeDownloadFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[\\r\\n\"\\\\/;]+"), "_").trim().take(120)
        return cleaned.ifBlank { "download.bin" }
    }

    private fun listSharedDocuments(context: Context): JSONObject {
        val cr = context.contentResolver
        val docPerms = cr.persistedUriPermissions.filter {
            it.isReadPermission && !DocumentsContract.isTreeUri(it.uri)
        }
        val itemsArr = JSONArray()
        docPerms.forEach { perm ->
            val uri = perm.uri
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Shared File"
            var size = 0L
            val mime = cr.getType(uri).orEmpty().ifBlank { resolveMimeType(name, null) }
            runCatching {
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx).orEmpty().ifBlank { name }
                        if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
                    }
                }
            }
            itemsArr.put(
                JSONObject().apply {
                    put("docId", uri.toString())
                    put("name", name)
                    put("mimeType", mime)
                    put("isDir", false)
                    put("sizeBytes", size)
                    put("lastModified", perm.persistedTime)
                }
            )
        }
        return JSONObject().apply {
            put("ok", true)
            put("treeUri", SHARED_FILES_ROOT)
            put("rootDocId", "")
            put("docId", "")
            put("folderName", "Shared Files & Downloads")
            put("isRoot", true)
            put("writable", true)
            put("items", itemsArr)
        }
    }

    private fun findPersistedTreePermission(cr: ContentResolver, treeUriStr: String): UriPermission? {
        return cr.persistedUriPermissions.firstOrNull {
            it.isReadPermission && DocumentsContract.isTreeUri(it.uri) && it.uri.toString() == treeUriStr
        }
    }

    private fun resolveTreeDisplayName(cr: ContentResolver, treeUri: Uri): String {
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrDefault("")
        if (treeDocId.isNotBlank()) {
            resolveDocDisplayName(cr, treeUri, treeDocId)?.let { return it }
            val fallback = treeDocId.substringAfter(':', treeDocId).substringAfterLast('/')
            if (fallback.isNotBlank()) return fallback
        }
        return treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null } ?: "Shared Folder"
    }

    private fun resolveDocDisplayName(cr: ContentResolver, treeUri: Uri, docId: String): String? {
        return runCatching {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            cr.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    c.getString(0)?.takeIf { it.isNotBlank() }
                } else null
            }
        }.getOrNull()
    }

    private fun sanitizeFileName(raw: String): String? {
        val cleaned = raw
            .replace('/', '_')
            .replace('\\', '_')
            .replace(Regex("[\\x00-\\x1F\\x7F]"), "")
            .trim()
            .take(120)
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") return null
        return cleaned
    }

    private fun resolveMimeType(fileName: String, hint: String?): String {
        val cleanHint = hint?.trim()?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        if (cleanHint != null) return cleanHint
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isNotBlank()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return "application/octet-stream"
    }
}
