package com.passwordmanager.android.test

import com.passwordmanager.android.data.SystemClipboard

class FakeSystemClipboard : SystemClipboard {
    var content = ""
    /** Faux quand Android cache le contenu à une appli en arrière-plan. */
    var readable = true
    private var ours = false

    override fun put(secret: String) { content = secret; ours = true }
    override fun clear() { content = ""; ours = false }
    override fun holdsOurs(): Boolean? = if (readable) ours else null
    fun copyElsewhere(text: String) { content = text; ours = false }
}
