package com.passwordmanager.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.android.ui.theme.strengthColor
import com.passwordmanager.android.ui.theme.strengthTextColor
import com.passwordmanager.crypto.PasswordStrengthAnalyzer
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.util.SecureWiper

/** Force d'un mot de passe en cours de saisie ; rien tant qu'il est vide. */
@Composable
fun PasswordStrengthBar(password: String, modifier: Modifier = Modifier) {
    if (password.isEmpty()) return
    val (strength, score) = remember(password) {
        val chars = password.toCharArray()
        val rated = PasswordStrengthAnalyzer.analyze(chars) to PasswordStrengthAnalyzer.getScore(chars)
        SecureWiper.wipe(chars)
        rated
    }
    StrengthBar(strength, score, modifier)
}

@Composable
fun StrengthBar(strength: Strength, score: Int, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(targetValue = score / 100f, label = "strength_progress")
    val color by animateColorAsState(targetValue = strengthColor(strength), label = "strength_color")

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.strength_label), style = MaterialTheme.typography.labelMedium)
            Text(
                stringResource(strengthLabel(strength)),
                style = MaterialTheme.typography.labelMedium,
                color = strengthTextColor(strength)
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            // Le texte au-dessus le dit déjà.
            modifier = Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics {},
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    }
}

fun strengthLabel(strength: Strength): Int = when (strength) {
    Strength.WEAK -> R.string.strength_weak
    Strength.MEDIUM -> R.string.strength_medium
    Strength.STRONG -> R.string.strength_strong
    Strength.VERY_STRONG -> R.string.strength_very_strong
}
