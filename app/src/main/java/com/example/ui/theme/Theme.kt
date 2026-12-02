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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppThemePalette
import com.example.domain.model.ThemeMode

@Immutable
data class AlMamoExtendedColors(
    val isDark: Boolean,
    val headerContainer: Color,
    val onHeaderContainer: Color,
    val headerAccent: Color,
    val navBarContainer: Color,
    val navBarActive: Color,
    val navBarInactive: Color,
    val heroCardStart: Color,
    val heroCardEnd: Color,
    val onHeroCard: Color,
    val heroAccent: Color,
    val actionSaleBg: Color,
    val onActionSale: Color,
    val actionPurchaseBg: Color,
    val onActionPurchase: Color,
    val actionAddBg: Color,
    val onActionAdd: Color,
    val actionStocktakeBg: Color,
    val onActionStocktake: Color,
    val cardBorder: Color,
    val profit: Color,
    val profitContainer: Color,
    val onProfitContainer: Color,
    val loss: Color,
    val lossContainer: Color,
    val onLossContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val alertBannerBg: Color,
    val alertBannerText: Color,
    val alertBannerIconBg: Color,
    val financialCardStart: Color = FinancialCharcoalStart,
    val financialCardEnd: Color = FinancialCharcoalEnd,
    val financialCardElevated: Color = FinancialCharcoalElevated,
    val financialGoldAccent: Color = FinancialGoldRich,
    val financialGoldText: Color = FinancialGoldBright,
    val financialGoldBorder: Color = FinancialGoldBorder,
    val financialCobaltAccent: Color = FinancialCobaltAccent
)

private val DaylightSlateExtended = AlMamoExtendedColors(
    isDark = false,
    headerContainer = SlateCharcoal,
    onHeaderContainer = Color.White,
    headerAccent = LimeAccent,
    navBarContainer = SlateCharcoal,
    navBarActive = LimeAccent,
    navBarInactive = Color(0xFF94A3B8),
    heroCardStart = SlateHeroStart,
    heroCardEnd = SlateHeroEnd,
    onHeroCard = Color.White,
    heroAccent = LimeAccent,
    actionSaleBg = LimeActionBg,
    onActionSale = OnLimeAction,
    actionPurchaseBg = PurchaseOrangeBg,
    onActionPurchase = Color.White,
    actionAddBg = SlateCharcoal,
    onActionAdd = Color.White,
    actionStocktakeBg = StocktakeGreenBg,
    onActionStocktake = Color.White,
    cardBorder = DaylightBorder,
    profit = ProfitEmerald,
    profitContainer = ProfitEmeraldContainer,
    onProfitContainer = OnProfitEmeraldContainer,
    loss = LossCrimson,
    lossContainer = LossCrimsonContainer,
    onLossContainer = OnLossCrimsonContainer,
    warning = WarningAmber,
    warningContainer = WarningAmberContainer,
    onWarningContainer = OnWarningAmberContainer,
    alertBannerBg = Color(0xFFEBF7ED),
    alertBannerText = Color(0xFF1B3A24),
    alertBannerIconBg = Color(0xFF81D899)
)

private val DaylightCobaltExtended = AlMamoExtendedColors(
    isDark = false,
    headerContainer = IndigoDark,
    onHeaderContainer = Color.White,
    headerAccent = Color(0xFFFBBF24),
    navBarContainer = Color.White,
    navBarActive = IndigoPrimary,
    navBarInactive = Color(0xFF64748B),
    heroCardStart = IndigoDark,
    heroCardEnd = IndigoPrimary,
    onHeroCard = Color.White,
    heroAccent = Color(0xFF4ADE80),
    actionSaleBg = IndigoPrimary,
    onActionSale = Color.White,
    actionPurchaseBg = SafetyOrange,
    onActionPurchase = Color.White,
    actionAddBg = Color(0xFF1E293B),
    onActionAdd = Color.White,
    actionStocktakeBg = ProfitEmerald,
    onActionStocktake = Color.White,
    cardBorder = Color(0xFFDCE4F0),
    profit = ProfitEmerald,
    profitContainer = ProfitEmeraldContainer,
    onProfitContainer = OnProfitEmeraldContainer,
    loss = LossCrimson,
    lossContainer = LossCrimsonContainer,
    onLossContainer = OnLossCrimsonContainer,
    warning = WarningAmber,
    warningContainer = WarningAmberContainer,
    onWarningContainer = OnWarningAmberContainer,
    alertBannerBg = IndigoContainer,
    alertBannerText = OnIndigoContainer,
    alertBannerIconBg = Color(0xFF93C5FD)
)

private val DaylightEmeraldExtended = AlMamoExtendedColors(
    isDark = false,
    headerContainer = EmeraldDark,
    onHeaderContainer = Color.White,
    headerAccent = Color(0xFFFCD34D),
    navBarContainer = Color.White,
    navBarActive = EmeraldPrimary,
    navBarInactive = Color(0xFF6B7280),
    heroCardStart = EmeraldDark,
    heroCardEnd = EmeraldPrimary,
    onHeroCard = Color.White,
    heroAccent = Color(0xFFA7F3D0),
    actionSaleBg = EmeraldPrimary,
    onActionSale = Color.White,
    actionPurchaseBg = WarmGold,
    onActionPurchase = Color.White,
    actionAddBg = SlateCharcoal,
    onActionAdd = Color.White,
    actionStocktakeBg = Color(0xFF047857),
    onActionStocktake = Color.White,
    cardBorder = Color(0xFFD5E3DF),
    profit = ProfitEmerald,
    profitContainer = ProfitEmeraldContainer,
    onProfitContainer = OnProfitEmeraldContainer,
    loss = LossCrimson,
    lossContainer = LossCrimsonContainer,
    onLossContainer = OnLossCrimsonContainer,
    warning = WarningAmber,
    warningContainer = WarningAmberContainer,
    onWarningContainer = OnWarningAmberContainer,
    alertBannerBg = EmeraldContainer,
    alertBannerText = OnEmeraldContainer,
    alertBannerIconBg = Color(0xFF5EEAD4)
)

private val MidnightCarbonExtended = AlMamoExtendedColors(
    isDark = true,
    headerContainer = DarkSurface,
    onHeaderContainer = DarkOnSurface,
    headerAccent = DarkLimeAccent,
    navBarContainer = DarkSurface,
    navBarActive = DarkLimeAccent,
    navBarInactive = DarkOnSurfaceVariant,
    heroCardStart = Color(0xFF1A2332),
    heroCardEnd = Color(0xFF0F172A),
    onHeroCard = DarkOnSurface,
    heroAccent = DarkLimeAccent,
    actionSaleBg = DarkLimeAccent,
    onActionSale = OnLimeAction,
    actionPurchaseBg = DarkSecondary,
    onActionPurchase = DarkOnSecondary,
    actionAddBg = DarkSurfaceVariant,
    onActionAdd = DarkOnSurface,
    actionStocktakeBg = Color(0xFF22C55E),
    onActionStocktake = Color(0xFF052E16),
    cardBorder = DarkOutline,
    profit = Color(0xFF34D399),
    profitContainer = DarkProfitContainer,
    onProfitContainer = Color(0xFFA7F3D0),
    loss = Color(0xFFF87171),
    lossContainer = DarkLossContainer,
    onLossContainer = Color(0xFFFECACA),
    warning = Color(0xFFFBBF24),
    warningContainer = DarkWarningContainer,
    onWarningContainer = Color(0xFFFDE68A),
    alertBannerBg = DarkProfitContainer,
    alertBannerText = Color(0xFFA7F3D0),
    alertBannerIconBg = Color(0xFF10B981)
)

val LocalAlMamoColors = staticCompositionLocalOf { DaylightSlateExtended }

private val DaylightSlateColors = lightColorScheme(
    primary = SlateCharcoal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2EAEF),
    onPrimaryContainer = SlateCharcoalDeep,
    secondary = SafetyOrange,
    onSecondary = Color.White,
    secondaryContainer = OrangeContainer,
    onSecondaryContainer = OnOrangeContainer,
    tertiary = StocktakeGreenBg,
    onTertiary = Color.White,
    tertiaryContainer = ProfitEmeraldContainer,
    onTertiaryContainer = OnProfitEmeraldContainer,
    error = LossCrimson,
    onError = Color.White,
    errorContainer = LossCrimsonContainer,
    onErrorContainer = OnLossCrimsonContainer,
    background = DaylightCanvas,
    onBackground = DaylightTextPrimary,
    surface = DaylightCard,
    onSurface = DaylightTextPrimary,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightTextSecondary,
    outline = DaylightBorder
)

private val DaylightCobaltColors = lightColorScheme(
    primary = IndigoPrimary,
    onPrimary = Color.White,
    primaryContainer = IndigoContainer,
    onPrimaryContainer = OnIndigoContainer,
    secondary = SafetyOrange,
    onSecondary = Color.White,
    secondaryContainer = OrangeContainer,
    onSecondaryContainer = OnOrangeContainer,
    tertiary = ProfitEmerald,
    onTertiary = Color.White,
    tertiaryContainer = ProfitEmeraldContainer,
    onTertiaryContainer = OnProfitEmeraldContainer,
    error = LossCrimson,
    onError = Color.White,
    errorContainer = LossCrimsonContainer,
    onErrorContainer = OnLossCrimsonContainer,
    background = CobaltCanvas,
    onBackground = DaylightTextPrimary,
    surface = DaylightCard,
    onSurface = DaylightTextPrimary,
    surfaceVariant = Color(0xFFE6ECF6),
    onSurfaceVariant = DaylightTextSecondary,
    outline = Color(0xFFCBD5E1)
)

private val DaylightEmeraldColors = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = OnEmeraldContainer,
    secondary = WarmGold,
    onSecondary = Color.White,
    secondaryContainer = WarningAmberContainer,
    onSecondaryContainer = OnWarningAmberContainer,
    tertiary = SlateCharcoal,
    onTertiary = Color.White,
    tertiaryContainer = ProfitEmeraldContainer,
    onTertiaryContainer = OnProfitEmeraldContainer,
    error = LossCrimson,
    onError = Color.White,
    errorContainer = LossCrimsonContainer,
    onErrorContainer = OnLossCrimsonContainer,
    background = EmeraldCanvas,
    onBackground = DaylightTextPrimary,
    surface = DaylightCard,
    onSurface = DaylightTextPrimary,
    surfaceVariant = Color(0xFFE4ECE9),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFCBD5D1)
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = OrangeContainer,
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = DarkProfitContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = DarkLossContainer,
    onErrorContainer = Color(0xFFFECACA),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

object AlMamoColors {
    val current: AlMamoExtendedColors
        @Composable get() = LocalAlMamoColors.current
}

@Composable
fun AlMamoTheme(
    palette: AppThemePalette = AppThemePalette.DAYLIGHT_SLATE,
    themeMode: ThemeMode? = null,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val effectivePalette = when {
        palette == AppThemePalette.SYSTEM_AUTO -> if (systemDark) AppThemePalette.MIDNIGHT_CARBON else AppThemePalette.DAYLIGHT_SLATE
        themeMode == ThemeMode.DARK -> AppThemePalette.MIDNIGHT_CARBON
        else -> palette
    }

    val (colors, extended) = when (effectivePalette) {
        AppThemePalette.DAYLIGHT_SLATE -> DaylightSlateColors to DaylightSlateExtended
        AppThemePalette.DAYLIGHT_COBALT -> DaylightCobaltColors to DaylightCobaltExtended
        AppThemePalette.DAYLIGHT_EMERALD -> DaylightEmeraldColors to DaylightEmeraldExtended
        AppThemePalette.MIDNIGHT_CARBON -> DarkColors to MidnightCarbonExtended
        AppThemePalette.SYSTEM_AUTO -> DaylightSlateColors to DaylightSlateExtended
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalAlMamoColors provides extended
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
