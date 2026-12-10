package com.example.voice

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

enum class VoskModelStatus {
    NOT_INSTALLED,
    READY
}

/**
 * Local offline speech recognition engine backed by Vosk.
 * Operates completely offline without any API keys or network calls.
 */
class VoskAsrEngine(private val context: Context) {

    private var activeModel: Model? = null
    private var activeService: SpeechService? = null

    private val _modelStatus = MutableStateFlow(detectLocalModel())
    val modelStatus: StateFlow<VoskModelStatus> = _modelStatus.asStateFlow()

    fun modelDirectory(): File = File(context.filesDir, "vosk-model")

    fun detectLocalModel(): VoskModelStatus {
        val dir = modelDirectory()
        val valid = dir.isDirectory && (File(dir, "conf").exists() || File(dir, "am").exists())
        return if (valid) VoskModelStatus.READY else VoskModelStatus.NOT_INSTALLED
    }

    suspend fun loadModelIfPresent(overridePath: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (activeModel != null) return@runCatching
            val dir = overridePath?.let(::File)?.takeIf { it.isDirectory } ?: modelDirectory()
            check(dir.isDirectory && (File(dir, "conf").exists() || File(dir, "am").exists())) {
                "Vosk offline model not found at ${dir.absolutePath}"
            }
            activeModel = Model(dir.absolutePath)
            _modelStatus.value = VoskModelStatus.READY
        }
    }

    suspend fun importModelFromTree(treeUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = modelDirectory()
            if (dest.exists()) dest.deleteRecursively()
            dest.mkdirs()

            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            mirrorTree(treeUri, rootDocId, dest)

            val valid = File(dest, "conf").exists() || File(dest, "am").exists()
            if (!valid) {
                dest.deleteRecursively()
                error("Selected folder does not contain a valid unpacked Vosk acoustic model.")
            }
            activeModel?.close()
            activeModel = Model(dest.absolutePath)
            _modelStatus.value = VoskModelStatus.READY
            dest.absolutePath
        }
    }

    private fun mirrorTree(treeUri: Uri, parentDocId: String, targetFolder: File) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        context.contentResolver.query(childrenUri, cols, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                val mime = cursor.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val sub = File(targetFolder, name).apply { mkdirs() }
                    mirrorTree(treeUri, id, sub)
                } else {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    context.contentResolver.openInputStream(docUri)?.use { input ->
                        File(targetFolder, name).outputStream().use { out -> input.copyTo(out) }
                    }
                }
            }
        }
    }

    fun start(
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        val model = activeModel ?: return false
        return runCatching {
            stop()
            val recognizer = Recognizer(model, 16000.0f)
            val service = SpeechService(recognizer, 16000.0f)
            activeService = service
            service.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    parseField(hypothesis, "partial").takeIf { it.isNotEmpty() }?.let(onPartial)
                }

                override fun onResult(hypothesis: String?) {
                    parseField(hypothesis, "text").takeIf { it.isNotEmpty() }?.let(onResult)
                }

                override fun onFinalResult(hypothesis: String?) {
                    parseField(hypothesis, "text").takeIf { it.isNotEmpty() }?.let(onResult)
                }

                override fun onError(exception: Exception?) {
                    onError(exception?.message ?: "Vosk recognition error")
                }

                override fun onTimeout() {
                    onError("Vosk recognition timed out")
                }
            })
            true
        }.getOrElse { err ->
            onError(err.message ?: "Unable to start Vosk offline recognizer")
            false
        }
    }

    fun stop() {
        runCatching {
            activeService?.stop()
            activeService?.shutdown()
        }
        activeService = null
    }

    fun release() {
        stop()
        runCatching { activeModel?.close() }
        activeModel = null
    }

    private fun parseField(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        return runCatching { JSONObject(json).optString(key, "").trim() }.getOrDefault("")
    }
}
