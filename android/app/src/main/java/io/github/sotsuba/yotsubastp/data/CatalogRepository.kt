package io.github.sotsuba.yotsubastp.data

import android.content.Context
import io.github.sotsuba.yotsubastp.model.Catalog

/** The bundled catalog (assets/data.json), parsed once per process. A broken catalog is a build error: let it crash. */
object CatalogRepository {
    private const val ASSET = "data.json"

    @Volatile
    private var cached: Catalog? = null

    fun get(context: Context): Catalog = cached ?: synchronized(this) {
        cached ?: CatalogParser.parse(
            context.applicationContext.assets.open(ASSET).bufferedReader().use { it.readText() },
        ).also { cached = it }
    }
}
