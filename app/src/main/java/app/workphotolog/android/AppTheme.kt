package app.workphotolog.android

import android.os.Build
import android.view.Window
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

internal enum class AppAppearance(val label: String) { DEVICE("Device"), LIGHT("Light"), DARK("Dark") }

internal enum class AppPalette(val label: String, val sample: Color?) {
    FINCH("Finch green", Color(0xff284e39)),
    HARBOR("Harbor blue", Color(0xff23577a)),
    CLAY("Red clay", Color(0xff843e28)),
    WALLPAPER("Wallpaper", null),
}

private val LightFinch = lightColorScheme(
    primary = Color(0xff284e39),
    onPrimary = Color.White,
    primaryContainer = Color(0xffdcebd5),
    onPrimaryContainer = Color(0xff163223),
    secondaryContainer = Color(0xffe4ebd9),
    onSecondaryContainer = Color(0xff243821),
    surface = Color(0xfff8f5ec),
    onSurface = Color(0xff202a22),
    surfaceVariant = Color(0xffe4e7d8),
    onSurfaceVariant = Color(0xff424739),
    outline = Color(0xff727766),
    outlineVariant = Color(0xffc5cbba),
    background = Color(0xfff8f5ec),
    onBackground = Color(0xff202a22),
    surfaceTint = Color(0xff284e39),
    surfaceContainerLow = Color(0xfff1f1e7),
    surfaceContainer = Color(0xffebeee0),
    surfaceContainerHigh = Color(0xffe8eadc),
    surfaceContainerHighest = Color(0xffe4e7d8),
    inverseSurface = Color(0xff303829),
    inverseOnSurface = Color(0xfff1f1e7),
    inversePrimary = Color(0xffc0d692),
)

private val DarkFinch = darkColorScheme(
    primary = Color(0xffc0d692),
    onPrimary = Color(0xff273810),
    primaryContainer = Color(0xff374d20),
    onPrimaryContainer = Color(0xffe0efbf),
    secondaryContainer = Color(0xff3d4d36),
    onSecondaryContainer = Color(0xffe3eedb),
    surface = Color(0xff1d2118),
    onSurface = Color(0xffeef0e7),
    surfaceVariant = Color(0xff404638),
    onSurfaceVariant = Color(0xffc5ccba),
    outline = Color(0xff8d9684),
    outlineVariant = Color(0xff535b4c),
    background = Color(0xff1d2118),
    onBackground = Color(0xffeef0e7),
    surfaceTint = Color(0xffc0d692),
    surfaceContainerLow = Color(0xff23281d),
    surfaceContainer = Color(0xff282d22),
    surfaceContainerHigh = Color(0xff33392d),
    surfaceContainerHighest = Color(0xff404638),
    inverseSurface = Color(0xffe4e7d8),
    inverseOnSurface = Color(0xff202a22),
    inversePrimary = Color(0xff284e39),
)

@Composable
internal fun WorkPhotoTheme(dark: Boolean, palette: AppPalette, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colors = remember(dark, palette, context, configuration) {
        val base = if (dark) DarkFinch else LightFinch
        when (palette) {
            AppPalette.FINCH -> base
            AppPalette.WALLPAPER -> if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else base
            AppPalette.HARBOR -> if (dark) base.copy(
                primary = Color(0xffa5d1f6), onPrimary = Color(0xff12334d),
                primaryContainer = Color(0xff224964), onPrimaryContainer = Color(0xffd2eaff),
                secondaryContainer = Color(0xff334858), onSecondaryContainer = Color(0xffd6e7f5),
                surfaceTint = Color(0xffa5d1f6), inversePrimary = Color(0xff23577a),
            ) else base.copy(
                primary = Color(0xff23577a), primaryContainer = Color(0xffd4ebfc),
                onPrimaryContainer = Color(0xff133752), secondaryContainer = Color(0xffe0ebf4),
                onSecondaryContainer = Color(0xff223d51), surfaceTint = Color(0xff23577a),
                inversePrimary = Color(0xffa5d1f6),
            )
            AppPalette.CLAY -> if (dark) base.copy(
                primary = Color(0xffffb69e), onPrimary = Color(0xff512417),
                primaryContainer = Color(0xff6b3525), onPrimaryContainer = Color(0xffffdece),
                secondaryContainer = Color(0xff553d34), onSecondaryContainer = Color(0xfff4ded5),
                surfaceTint = Color(0xffffb69e), inversePrimary = Color(0xff843e28),
            ) else base.copy(
                primary = Color(0xff843e28), primaryContainer = Color(0xffffdbcc),
                onPrimaryContainer = Color(0xff4d2216), secondaryContainer = Color(0xfff4e4dc),
                onSecondaryContainer = Color(0xff4b352c), surfaceTint = Color(0xff843e28),
                inversePrimary = Color(0xffffb69e),
            )
        }
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface, content = content)
    }
}

@Composable
internal fun MatchDialogSystemBars(modalWindow: Window? = null) {
    val view = LocalView.current
    val window = modalWindow ?: (view.parent as? DialogWindowProvider)?.window ?: return
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
