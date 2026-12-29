package com.passwordmanager.android.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** Durée pendant laquelle un bouton de copie montre que c'est fait. */
const val COPIED_MILLIS = 2_000L

/** Ce qui vient d'être copié ([what] : un champ, une ligne), pour que son bouton le montre un instant. */
@Stable
class CopyFeedback<T> {
    var what by mutableStateOf<T?>(null)
        internal set
    internal var count by mutableIntStateOf(0)

    fun show(copied: T) {
        what = copied
        count++
    }
}

@Composable
fun <T> rememberCopyFeedback(): CopyFeedback<T> {
    val feedback = remember { CopyFeedback<T>() }
    LaunchedEffect(feedback.count) {
        delay(COPIED_MILLIS)
        feedback.what = null
    }
    return feedback
}
