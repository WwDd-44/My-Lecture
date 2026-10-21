package org.signbridge.app

import android.app.Application
import kotlinx.coroutines.Dispatchers
import org.signbridge.app.content.CatalogProvider
import org.signbridge.app.content.RoomCatalogRepository
import org.signbridge.app.content.db.CatalogDatabase
import org.signbridge.app.media.ContentMediaResolver
import org.signbridge.app.memo.MemoRepository
import org.signbridge.app.memo.RoomMemoRepository
import org.signbridge.app.translation.CatalogPhraseTranslator
import org.signbridge.app.translation.DefaultTranslationService
import org.signbridge.app.translation.TranslationService

/** Manual dependency wiring. Swap an implementation here to replace a component. */
class AppContainer(app: Application) {
    private val database = CatalogDatabase.create(app)

    val catalog: CatalogProvider = RoomCatalogRepository(app, database.catalogDao(), Dispatchers.IO)

    val translation: TranslationService = DefaultTranslationService(
        translator = CatalogPhraseTranslator(catalog),
        catalog = catalog,
        mediaResolver = ContentMediaResolver(app.assets, catalog, Dispatchers.IO),
    )

    val memos: MemoRepository = RoomMemoRepository(database.memoDao(), Dispatchers.IO)
}

class SignBridgeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
