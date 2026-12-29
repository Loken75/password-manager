package com.passwordmanager.android.ui.generator

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.data.copySecret
import com.passwordmanager.android.ui.components.BottomActions
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.StrengthBar
import com.passwordmanager.android.ui.components.SwitchRow
import com.passwordmanager.android.ui.components.rememberCopyFeedback
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.theme.SecretTextStyle
import com.passwordmanager.android.ui.theme.spacing

/** Réglages du mot de passe à créer. */
class GeneratorActions(
    val setLength: (Int) -> Unit = {},
    val toggleUppercase: () -> Unit = {},
    val toggleLowercase: () -> Unit = {},
    val toggleDigits: () -> Unit = {},
    val toggleSpecial: () -> Unit = {},
    val toggleExcludeAmbiguous: () -> Unit = {},
    val generate: () -> Unit = {},
    val copy: () -> Unit = {}
)

/** Un onglet ; ou, avec [onUsePassword], ouvert depuis une saisie pour y mettre le mot de passe. */
@Composable
fun GeneratorScreen(
    onBack: (() -> Unit)? = null,
    onUsePassword: ((CharArray) -> Unit)? = null,
    viewModel: GeneratorViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    GeneratorContent(
        state = state,
        onBack = onBack,
        onUse = onUsePassword?.let { use -> { use(state.password.clone()) } },
        actions = GeneratorActions(
            setLength = viewModel::setLength,
            toggleUppercase = viewModel::toggleUppercase,
            toggleLowercase = viewModel::toggleLowercase,
            toggleDigits = viewModel::toggleDigits,
            toggleSpecial = viewModel::toggleSpecial,
            toggleExcludeAmbiguous = viewModel::toggleExcludeAmbiguous,
            generate = viewModel::generate,
            copy = { context.copySecret(String(state.password)) }
        )
    )
}

@Composable
fun GeneratorContent(
    state: GeneratorUiState,
    onBack: (() -> Unit)?,
    onUse: (() -> Unit)?,
    actions: GeneratorActions
) {
    // Le message disparaît dès qu'un autre mot de passe s'affiche.
    val copied = rememberCopyFeedback<CharArray>()
    val copyText = stringResource(
        if (copied.what === state.password) R.string.entry_copied else R.string.generator_copy
    )
    val copy = {
        actions.copy()
        copied.show(state.password)
    }

    Scaffold(
        topBar = { ScreenTopBar(stringResource(R.string.generator_title), onBack) },
        bottomBar = {
            BottomActions {
                Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                    OutlinedButton(
                        onClick = if (onUse == null) actions.generate else copy,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                    ) {
                        Text(
                            if (onUse == null) stringResource(R.string.generator_new) else copyText,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(onClick = onUse ?: copy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text(
                            if (onUse == null) copyText else stringResource(R.string.generator_use),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.spacing.screenEdge, vertical = MaterialTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.lg)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    // Entier, quelle que soit sa longueur : la page défile.
                    text = String(state.password),
                    style = SecretTextStyle.copy(fontSize = 22.sp, lineHeight = 32.sp),
                    modifier = Modifier.padding(MaterialTheme.spacing.lg)
                )
            }
            if (onUse != null) {
                OutlinedButton(onClick = actions.generate, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.generator_new))
                }
            }
            StrengthBar(state.strength, state.score)
            Length(state.length, actions.setLength)
            SectionCard {
                SwitchRow(stringResource(R.string.generator_uppercase), state.useUppercase, { actions.toggleUppercase() })
                HorizontalDivider()
                SwitchRow(stringResource(R.string.generator_lowercase), state.useLowercase, { actions.toggleLowercase() })
                HorizontalDivider()
                SwitchRow(stringResource(R.string.generator_digits), state.useDigits, { actions.toggleDigits() })
                HorizontalDivider()
                SwitchRow(stringResource(R.string.generator_special), state.useSpecial, { actions.toggleSpecial() })
                HorizontalDivider()
                SwitchRow(
                    stringResource(R.string.generator_exclude_ambiguous), state.excludeAmbiguous,
                    { actions.toggleExcludeAmbiguous() }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Length(length: Int, onChange: (Int) -> Unit) {
    val label = stringResource(R.string.generator_length)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label : $length", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            FilledTonalIconButton(onClick = { onChange(length - 1) }, enabled = length > GeneratorViewModel.MIN_LENGTH) {
                Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.generator_shorter))
            }
            FilledTonalIconButton(onClick = { onChange(length + 1) }, enabled = length < GeneratorViewModel.MAX_LENGTH) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.generator_longer))
            }
        }
        Slider(
            value = length.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = GeneratorViewModel.MIN_LENGTH.toFloat()..GeneratorViewModel.MAX_LENGTH.toFloat(),
            modifier = Modifier.semantics { contentDescription = label }
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
            LENGTHS.forEach {
                FilterChip(selected = it == length, onClick = { onChange(it) }, label = { Text(it.toString()) })
            }
        }
    }
}

private val LENGTHS = listOf(12, 16, 20, 32, 64)
