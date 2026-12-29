package com.passwordmanager.android.ui.components

import androidx.compose.ui.res.stringResource
import com.passwordmanager.android.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.passwordmanager.android.ui.theme.SecretTextStyle

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
    /** Validé par la touche du clavier ; `null` : elle passe au champ suivant. */
    onDone: (() -> Unit)? = null,
    /** Bouton de plus dans le champ, avant celui qui montre le secret. */
    action: @Composable (() -> Unit)? = null
) {
    val reveal = rememberSecretReveal()

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier,
        textStyle = SecretTextStyle,
        singleLine = true,
        isError = isError,
        supportingText = supportingText,
        visualTransformation = if (reveal.visible) VisualTransformation.None
            else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next
        ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        trailingIcon = {
            Row {
                action?.invoke()
                IconButton(onClick = { reveal.toggle() }) {
                    Icon(
                        imageVector = if (reveal.visible) Icons.Default.VisibilityOff
                            else Icons.Default.Visibility,
                        contentDescription = stringResource(
                            if (reveal.visible) R.string.field_hide else R.string.field_show, label
                        )
                    )
                }
            }
        }
    )
}
