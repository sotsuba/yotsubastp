package io.github.sotsuba.yotsubastp.fixtures

import io.github.sotsuba.yotsubastp.data.CatalogParser
import io.github.sotsuba.yotsubastp.data.EventData
import io.github.sotsuba.yotsubastp.model.Catalog
import java.io.File

/** The bundled catalog (assets/data.json), read from the module directory (unit tests run with it as working dir). */
object TestCatalog {
    val catalog: Catalog by lazy { CatalogParser.parse(File("src/main/assets/data.json").readText()) }

    fun featured(): EventData = EventData.featured(catalog)

    fun event(id: String): EventData = EventData.of(catalog, id)
}
