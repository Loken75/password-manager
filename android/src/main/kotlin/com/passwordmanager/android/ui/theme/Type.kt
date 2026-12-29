package com.passwordmanager.android.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.passwordmanager.android.R

/**
 * Atkinson Hyperlegible, dessinée pour que O et 0, ou I, l, 1 et | ne se confondent pas. Un caractère
 * absent vient des polices du système. Licence OFL dans assets/licences.
 */
val AtkinsonNext = FontFamily(
    Font(R.font.atkinson_next_regular),
    Font(R.font.atkinson_next_semibold, FontWeight.Medium),
    Font(R.font.atkinson_next_semibold, FontWeight.SemiBold),
    Font(R.font.atkinson_next_bold, FontWeight.Bold)
)

/** Pour les secrets, les identifiants et les empreintes. */
val AtkinsonMono = FontFamily(
    Font(R.font.atkinson_mono_regular),
    Font(R.font.atkinson_mono_semibold, FontWeight.SemiBold)
)

/**
 * Type scale — source: docs/design-system/tokens.json (primitive.font).
 * Material 3 scale; [AtkinsonNext] is used everywhere. Secrets (passwords, keys,
 * fingerprints, PINs) use the dedicated monospace [SecretTextStyle] — never a detoured
 * scale role. (bodySmall is now a real sans small-text style; it was previously monospace
 * by accident, which rendered login/settings hints in mono.)
 */
private val Scale = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp
    ),
    bodySmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    )
)

/** Tous les rôles, y compris ceux que [Scale] laisse par défaut, dans la même police. */
val Typography = Scale.run {
    fun TextStyle.next() = copy(fontFamily = AtkinsonNext)
    Typography(
        displayLarge.next(), displayMedium.next(), displaySmall.next(),
        headlineLarge.next(), headlineMedium.next(), headlineSmall.next(),
        titleLarge.next(), titleMedium.next(), titleSmall.next(),
        bodyLarge.next(), bodyMedium.next(), bodySmall.next(),
        labelLarge.next(), labelMedium.next(), labelSmall.next()
    )
}

/** Monospace style for displaying secret values (token: component.secretField.fontFamily). */
val SecretTextStyle = TextStyle(
    fontFamily = AtkinsonMono,
    fontSize = 16.sp,
    lineHeight = 24.sp
)
