package io.github.sotsuba.yotsubastp.ui.events

import android.content.Context
import io.github.sotsuba.yotsubastp.R
import io.github.sotsuba.yotsubastp.model.Category

/** Category names in the UI language: the catalog's labels are Vietnamese only, so known ids map to string resources. */
object CategoryNames {
    private val names = mapOf(
        "all" to R.string.category_all,
        "music" to R.string.category_music,
        "sports" to R.string.category_sports,
        "theatre" to R.string.category_theatre,
        "esports" to R.string.category_esports,
    )

    fun of(context: Context, category: Category): String = names[category.id]?.let(context::getString) ?: category.label
}
