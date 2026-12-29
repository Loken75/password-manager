package com.passwordmanager.android.test

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * Remplace Dispatchers.Main une seule fois pour tous les tests, sans jamais le rendre : un travail
 * d'arrière-plan qui revient sur Main pendant l'échange ferait échouer un test au hasard.
 */
class MainDispatcherExtension : BeforeAllCallback {
    override fun beforeAll(context: ExtensionContext) = install

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val install: Unit by lazy { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    }
}
