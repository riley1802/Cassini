package dev.riley.jarvis.data.attachments

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import dev.riley.jarvis.data.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * Brings picked photos and files into the app's private storage.
 *
 * The system pickers only lend the app a temporary read grant, so each pick is copied into
 * `files/attachments/` straight away. Nothing needs a storage permission: the photo picker,
 * the document picker and the camera app each hand over exactly what the user chose.
 */
interface AttachmentStore {
    /** Copies the content behind [uri] into app storage. Throws [IOException] if it can't be read. */
    suspend fun import(uri: Uri): Attachment

    /** A fresh file plus the content:// address a camera app may write a photo into. */
    fun newCameraTarget(): CameraTarget

    /** Turns a photo the camera wrote into [target] into an attachment. */
    suspend fun adoptCameraPhoto(target: CameraTarget): Attachment

    /** Removes an attachment's bytes, for one the user took back before sending. */
    suspend fun delete(attachment: Attachment)
}

data class CameraTarget(val file: File, val uri: Uri)

class LocalAttachmentStore(private val context: Context) : AttachmentStore {
    private val dir: File get() = File(context.filesDir, DIR).apply { mkdirs() }
    private val ids = AtomicLong(System.currentTimeMillis())

    override suspend fun import(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val displayName = queryName(uri) ?: "attachment"
        val id = ids.incrementAndGet()
        val target = File(dir, "$id-${safeFileName(displayName, mime)}")
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Nothing to read at $uri")
            input.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
        } catch (e: Exception) {
            target.delete()
            throw if (e is IOException) e else IOException("Couldn't read the picked item", e)
        }
        Attachment(id, displayName, mime, target.absolutePath, target.length())
    }

    override fun newCameraTarget(): CameraTarget {
        val file = File(dir, "${ids.incrementAndGet()}-photo.jpg")
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        return CameraTarget(file, uri)
    }

    override suspend fun adoptCameraPhoto(target: CameraTarget): Attachment = withContext(Dispatchers.IO) {
        if (!target.file.exists() || target.file.length() == 0L) {
            target.file.delete()
            throw IOException("The camera didn't save a photo")
        }
        val id = target.file.name.substringBefore('-').toLongOrNull() ?: ids.incrementAndGet()
        Attachment(id, "Photo", "image/jpeg", target.file.absolutePath, target.file.length())
    }

    override suspend fun delete(attachment: Attachment) {
        withContext(Dispatchers.IO) {
            val file = File(attachment.path)
            // Only ever delete inside our own folder.
            if (file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) file.delete()
        }
    }

    private fun queryName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    companion object {
        const val DIR = "attachments"
        fun authority(context: Context) = "${context.packageName}.attachments"

        /** Keeps a readable name but strips path separators and odd characters; adds an extension if missing. */
        internal fun safeFileName(
            name: String,
            mime: String,
            extensionFor: (String) -> String? = { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) },
        ): String {
            val cleaned = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim('.', ' ').take(80).ifEmpty { "attachment" }
            if (cleaned.contains('.')) return cleaned
            val ext = extensionFor(mime)
            return if (ext != null) "$cleaned.$ext" else cleaned
        }
    }
}
