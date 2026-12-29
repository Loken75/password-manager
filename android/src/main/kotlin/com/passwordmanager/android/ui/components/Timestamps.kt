package com.passwordmanager.android.ui.components

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.format.DateTimeParseException

/** Date du coffre (UTC) dans la langue et le fuseau du téléphone ; `null` si elle est illisible. */
@Composable
fun dateText(timestamp: String?): String? {
    val millis = timestampMillis(timestamp) ?: return null
    return DateUtils.formatDateTime(
        LocalContext.current, millis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME
    )
}

fun timestampMillis(timestamp: String?): Long? = try {
    timestamp?.let { Instant.parse(it).toEpochMilli() }
} catch (_: DateTimeParseException) {
    null
}
