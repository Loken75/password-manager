package com.passwordmanager.android.ui.components

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.passwordmanager.android.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Puce d'une date facultative : un appui ouvre le calendrier, où l'on peut aussi l'enlever. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateFilterChip(label: String, value: LocalDate?, onPick: (LocalDate?) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    FilterChip(
        selected = value != null,
        onClick = { showPicker = true },
        label = { Text(if (value != null) "$label ${value.format(MEDIUM_DATE)}" else label) }
    )
    if (showPicker) {
        val initMillis = value?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val dpState = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val d = dpState.selectedDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    onPick(d)
                    showPicker = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                if (value != null) {
                    TextButton(onClick = {
                        onPick(null)
                        showPicker = false
                    }) { Text(stringResource(R.string.filter_date_clear)) }
                }
                TextButton(onClick = { showPicker = false }) { Text(stringResource(android.R.string.cancel)) }
            }
        ) {
            DatePicker(state = dpState)
        }
    }
}

private val MEDIUM_DATE: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
