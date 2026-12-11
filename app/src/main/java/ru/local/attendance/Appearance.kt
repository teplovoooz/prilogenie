package ru.local.attendance

import android.content.Context
import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val light = lightColorScheme(
    primary = Color(0xFF00599F), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE7FF), onPrimaryContainer = Color(0xFF00305A),
    secondary = Color(0xFF315D80), secondaryContainer = Color(0xFFD8EAFA),
    onSecondaryContainer = Color(0xFF10324F), tertiary = Color(0xFF00599F),
    background = Color(0xFFF4FAFF), surface = Color.White, surfaceTint = Color(0xFF00599F),
    surfaceVariant = Color(0xFFDFEAF4), onSurfaceVariant = Color(0xFF394957)
)
private val dark = darkColorScheme(
    primary = Color(0xFF9DCCFF), onPrimary = Color(0xFF002D54),
    primaryContainer = Color(0xFF004778), onPrimaryContainer = Color(0xFFD3E8FF),
    secondary = Color(0xFFADD1F4), secondaryContainer = Color(0xFF203D58),
    onSecondaryContainer = Color(0xFFD2E7FC), tertiary = Color(0xFF9DCCFF),
    background = Color(0xFF101419), surface = Color(0xFF151B22), surfaceTint = Color(0xFF9DCCFF),
    surfaceVariant = Color(0xFF242F3B), onSurfaceVariant = Color(0xFFC2CFDE)
)

internal fun Context.appearancePreferences() = getSharedPreferences("appearance", Context.MODE_PRIVATE)

internal fun Context.syncStartupTheme(dark: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        )
    }
}

@Composable
internal fun AttendanceTheme(content: @Composable (Boolean, (Boolean) -> Unit) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.appearancePreferences() }
    var darkMode by remember(prefs) { mutableStateOf(prefs.getBoolean("dark_theme", false)) }
    LaunchedEffect(context, darkMode) {
        (context as? MainActivity)?.applySystemBars(darkMode)
    }
    MaterialTheme(colorScheme = if (darkMode) dark else light) {
        content(darkMode) { enabled ->
            darkMode = enabled
            prefs.edit().putBoolean("dark_theme", enabled).apply()
            context.syncStartupTheme(enabled)
        }
    }
}

@Composable
internal fun AppearanceDialog(darkMode: Boolean, setDark: (Boolean) -> Unit, close: () -> Unit) {
    val strings = LocalContext.current
    AlertDialog(onDismissRequest = close, title = { Text(strings.getString(R.string.settings)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(strings.getString(R.string.language), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.selectableGroup()) {
                for ((code, name) in listOf("ru" to "Русский", "en" to "English")) {
                    val selected = strings.interfaceLanguage() == code
                    Row(Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = {
                            if (!selected) {
                                strings.appearancePreferences().edit().putString("language", code).apply()
                                val activity = generateSequence(strings) { (it as? android.content.ContextWrapper)?.baseContext }
                                    .filterIsInstance<MainActivity>().first()
                                activity.recreate()
                            }
                        }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, onClick = null)
                        Text(name, Modifier.padding(start = 4.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val label = strings.getString(R.string.dark_theme)
                Text(label, Modifier.weight(1f))
                Switch(darkMode, setDark, modifier = Modifier.semantics { contentDescription = label })
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(strings.getString(R.string.done)) } })
}
