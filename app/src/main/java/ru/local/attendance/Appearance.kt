package ru.local.attendance

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class Accent(val label: Int, val ink: Color, val tint: Color) {
    GREEN(R.string.green, Color(0xFF17624C), Color(0xFFDAEFE5)),
    PURPLE(R.string.purple, Color(0xFF6750A4), Color(0xFFEADDFF)),
    BLUE(R.string.blue, Color(0xFF245A9B), Color(0xFFD8E8FF)),
    TEAL(R.string.teal, Color(0xFF00676D), Color(0xFFC0EFF0)),
    BURGUNDY(R.string.burgundy, Color(0xFF872C46), Color(0xFFFFD9E1)),
    PINK(R.string.pink, Color(0xFF963A72), Color(0xFFFFD8EB)),
    ORANGE(R.string.orange, Color(0xFF984700), Color(0xFFFFDFC7)),
    GRAPHITE(R.string.graphite, Color(0xFF49535D), Color(0xFFE0E6EC));

    val scheme = lightColorScheme(primary = ink, onPrimary = Color.White, primaryContainer = tint,
        onPrimaryContainer = ink, secondary = ink, secondaryContainer = tint, onSecondaryContainer = ink,
        surfaceTint = ink, background = Color(0xFFFAFCFA))
}

@Composable
internal fun AttendanceTheme(content: @Composable (Accent, (Accent) -> Unit) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var accent by remember(prefs) { mutableStateOf(Accent.values().find { it.name == prefs.getString("accent", null) } ?: Accent.GREEN) }
    MaterialTheme(colorScheme = accent.scheme) {
        content(accent) { chosen ->
            accent = chosen
            prefs.edit().putString("accent", chosen.name).apply()
        }
    }
}

@Composable
internal fun AppearanceDialog(accent: Accent, choose: (Accent) -> Unit, close: () -> Unit) {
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
                                strings.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("language", code).apply()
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
            Text(strings.getString(R.string.appearance_color), style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup()) {
                Accent.values().forEach { option ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = option == accent, role = Role.RadioButton, onClick = { choose(option) }),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(24.dp).background(option.ink, CircleShape))
                        Text(strings.getString(option.label), Modifier.weight(1f))
                        RadioButton(selected = option == accent, onClick = null)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(strings.getString(R.string.done)) } })
}
