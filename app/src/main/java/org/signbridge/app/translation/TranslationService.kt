package org.signbridge.app.translation

import org.signbridge.app.content.CatalogProvider
import org.signbridge.app.media.MediaResolution
import org.signbridge.app.media.MediaResolver

/** Text in, display-ready outcome out. The UI layer depends only on this. */
fun interface TranslationService {
    suspend fun translate(text: String): TranslationOutcome
}

/** [PhraseTranslator] backed by the current catalog snapshot. */
class CatalogPhraseTranslator(private val catalog: CatalogProvider) : PhraseTranslator {
    private var cached: Pair<Any, PhraseMatcher>? = null

    override suspend fun translate(text: String): TranslationResult {
        catalog.ensureLoaded()
        // No catalog: the whole input is reported as unsupported rather than dropped.
        val snapshot = catalog.currentSnapshot() ?: return PhraseMatcher(emptyList()).match(text)
        val matcher = cached?.takeIf { it.first === snapshot }?.second
            ?: PhraseMatcher(snapshot.entries).also { cached = snapshot to it }
        return matcher.match(text)
    }
}

/** Matching, then media resolution: two separate, replaceable steps. */
class DefaultTranslationService(
    private val translator: PhraseTranslator,
    private val catalog: CatalogProvider,
    private val mediaResolver: MediaResolver,
) : TranslationService {

    override suspend fun translate(text: String): TranslationOutcome {
        val result = translator.translate(text)
        val snapshot = catalog.currentSnapshot()
        val media = mutableMapOf<String, MediaResolution>()
        for (id in result.matchedContentIds.distinct()) {
            val entry = snapshot?.entry(id) ?: continue
            media[id] = mediaResolver.resolve(entry)
        }
        return TranslationOutcome.build(
            result = result,
            entryFor = { id -> snapshot?.entry(id) },
            mediaFor = { entry -> media.getValue(entry.id) },
        )
    }
}
