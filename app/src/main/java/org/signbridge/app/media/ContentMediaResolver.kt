package org.signbridge.app.media

import android.content.res.AssetManager
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.signbridge.app.content.CatalogInfo
import org.signbridge.app.content.CatalogProvider
import org.signbridge.app.content.CatalogSourceKind
import org.signbridge.app.content.SignEntry
import java.io.File
import java.io.IOException

/** Resolves media paths relative to whichever catalog folder is active (APK assets or device folder). */
class ContentMediaResolver(
    private val assets: AssetManager,
    private val catalog: CatalogProvider,
    private val io: CoroutineDispatcher,
) : MediaResolver {

    override suspend fun resolve(entry: SignEntry): MediaResolution = withContext(io) {
        val info = catalog.currentSnapshot()?.info
            ?: return@withContext MediaResolution.FileMissing(entry.mediaPath.orEmpty())
        MediaPolicy.resolve(
            entry = entry,
            fileExists = { path -> exists(info, path) },
            uriFor = { path -> uriFor(info, path) },
        )
    }

    private fun exists(info: CatalogInfo, path: String): Boolean = when (info.source) {
        CatalogSourceKind.DEVICE_FOLDER -> File(info.contentRoot, path).isFile
        CatalogSourceKind.BUNDLED_ASSETS -> try {
            assets.open("${info.contentRoot}/$path").close()
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun uriFor(info: CatalogInfo, path: String): String = when (info.source) {
        CatalogSourceKind.DEVICE_FOLDER -> Uri.fromFile(File(info.contentRoot, path)).toString()
        CatalogSourceKind.BUNDLED_ASSETS -> "asset:///${info.contentRoot}/$path"
    }
}
