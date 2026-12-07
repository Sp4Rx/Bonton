package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode

@Immutable
data class OndaSemanticColors(
    val brandTerracotta: Color,
    val brandTerracottaContainer: Color,
    val owedMint: Color,
    val owedMintContainer: Color,
    val debtCoral: Color,
    val debtCoralContainer: Color,
    val meshCobalt: Color,
    val meshCobaltContainer: Color,
    val treasurerAmber: Color,
    val treasurerAmberContainer: Color,
    val subtleBorder: Color,
    val isDark: Boolean
)

val LocalOndaColors = staticCompositionLocalOf {
    OndaSemanticColors(
        brandTerracotta = TerracottaPrimary,
        brandTerracottaContainer = TerracottaSoftContainer,
        owedMint = MonsoonTealLight,
        owedMintContainer = MonsoonTealContainerLight,
        debtCoral = VermilionDebtLight,
        debtCoralContainer = VermilionDebtContainerLight,
        meshCobalt = IndigoNearbyLight,
        meshCobaltContainer = IndigoNearbyContainerLight,
        treasurerAmber = MarigoldLeaderLight,
        treasurerAmberContainer = MarigoldLeaderContainerLight,
        subtleBorder = WarmHairline,
        isDark = false
    )
}

private val OndaLightColorScheme = lightColorScheme(
    primary = TerracottaPrimary,
    onPrimary = PureIvory,
    primaryContainer = TerracottaSoftContainer,
    onPrimaryContainer = Color(0xFF541807),
    secondary = MonsoonTealLight,
    onSecondary = PureIvory,
    secondaryContainer = MonsoonTealContainerLight,
    onSecondaryContainer = Color(0xFF04382D),
    tertiary = IndigoNearbyLight,
    onTertiary = PureIvory,
    tertiaryContainer = IndigoNearbyContainerLight,
    onTertiaryContainer = Color(0xFF0E2957),
    background = WarmCreamCanvas,
    onBackground = EspressoInk,
    surface = PureIvory,
    onSurface = EspressoInk,
    surfaceVariant = SoftSandSurface,
    onSurfaceVariant = WarmUmberSecondary,
    outline = WarmHairline,
    outlineVariant = WarmStoneSurface,
    error = VermilionDebtLight,
    onError = PureIvory,
    errorContainer = VermilionDebtContainerLight,
    onErrorContainer = Color(0xFF5A110F)
)

private val OndaDarkColorScheme = darkColorScheme(
    primary = TerracottaDark,
    onPrimary = EspressoNightCanvas,
    primaryContainer = TerracottaContainerDark,
    onPrimaryContainer = Color(0xFFFFD8CB),
    secondary = MonsoonTealDark,
    onSecondary = EspressoNightCanvas,
    secondaryContainer = MonsoonTealContainerDark,
    onSecondaryContainer = MonsoonTealDark,
    tertiary = IndigoNearbyDark,
    onTertiary = EspressoNightCanvas,
    tertiaryContainer = IndigoNearbyContainerDark,
    onTertiaryContainer = IndigoNearbyDark,
    background = EspressoNightCanvas,
    onBackground = CreamText,
    surface = RoastedCard,
    onSurface = CreamText,
    surfaceVariant = RoastedElevated,
    onSurfaceVariant = SandSecondary,
    outline = RoastedBorder,
    outlineVariant = RoastedElevated,
    error = VermilionDebtDark,
    onError = EspressoNightCanvas,
    errorContainer = VermilionDebtContainerDark,
    onErrorContainer = VermilionDebtDark
)

private val OndaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun OndaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (useDark) OndaDarkColorScheme else OndaLightColorScheme
    val semanticColors = if (useDark) {
        OndaSemanticColors(
            brandTerracotta = TerracottaDark,
            brandTerracottaContainer = TerracottaContainerDark,
            owedMint = MonsoonTealDark,
            owedMintContainer = MonsoonTealContainerDark,
            debtCoral = VermilionDebtDark,
            debtCoralContainer = VermilionDebtContainerDark,
            meshCobalt = IndigoNearbyDark,
            meshCobaltContainer = IndigoNearbyContainerDark,
            treasurerAmber = MarigoldLeaderDark,
            treasurerAmberContainer = MarigoldLeaderContainerDark,
            subtleBorder = RoastedBorder,
            isDark = true
        )
    } else {
        OndaSemanticColors(
            brandTerracotta = TerracottaPrimary,
            brandTerracottaContainer = TerracottaSoftContainer,
            owedMint = MonsoonTealLight,
            owedMintContainer = MonsoonTealContainerLight,
            debtCoral = VermilionDebtLight,
            debtCoralContainer = VermilionDebtContainerLight,
            meshCobalt = IndigoNearbyLight,
            meshCobaltContainer = IndigoNearbyContainerLight,
            treasurerAmber = MarigoldLeaderLight,
            treasurerAmberContainer = MarigoldLeaderContainerLight,
            subtleBorder = WarmHairline,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalOndaColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = OndaTypography,
            shapes = OndaShapes,
            content = content
        )
    }
}
