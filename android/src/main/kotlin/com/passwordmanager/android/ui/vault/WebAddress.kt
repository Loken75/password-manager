package com.passwordmanager.android.ui.vault

private val BARE_ADDRESS = Regex("""[\w-]+(\.[\w-]+)+(:\d+)?([/?#]\S*)?""")

/** Adresse à ouvrir dans le navigateur, ou `null` : une entrée ne doit pas pouvoir lancer autre chose. */
fun webAddress(url: String): String? {
    val text = url.trim()
    return when {
        text.startsWith("https://", ignoreCase = true) || text.startsWith("http://", ignoreCase = true) -> text
        BARE_ADDRESS.matches(text) -> "https://$text"
        else -> null
    }
}
