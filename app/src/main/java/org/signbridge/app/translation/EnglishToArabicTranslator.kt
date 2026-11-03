package org.signbridge.app.translation

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Machine translation of English text into Arabic, so English speech or typing can be
 * matched against the Arabic sign phrases. The output is a suggestion for the editable
 * field, never a reviewed translation.
 */
interface EnglishToArabicTranslator {

    /** @throws TextTranslationException when the model can't be downloaded or translation fails. */
    suspend fun toArabic(english: String): String

    fun close()
}

class TextTranslationException(val modelDownload: Boolean, cause: Throwable?) : Exception(cause)

/**
 * [EnglishToArabicTranslator] backed by ML Kit's on-device translator. The English–Arabic
 * model (about 30 MB) is downloaded once on first use, which needs internet; after that,
 * translation runs offline and the text never leaves the device.
 */
class MlKitEnglishToArabicTranslator : EnglishToArabicTranslator {

    private val translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.ARABIC)
            .build(),
    )

    override suspend fun toArabic(english: String): String {
        try {
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        } catch (e: Exception) {
            throw TextTranslationException(modelDownload = true, cause = e)
        }
        return try {
            translator.translate(english).await().trim()
        } catch (e: Exception) {
            throw TextTranslationException(modelDownload = false, cause = e)
        }
    }

    override fun close() = translator.close()

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { if (cont.isActive) cont.resume(it) }
        addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
