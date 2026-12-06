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

internal enum class Accent(val label: String, val ink: Color, val tint: Color) {
    GREEN("Зелёный", Color(0xFF17624C), Color(0xFFDAEFE5)),
    PURPLE("Фиолетовый", Color(0xFF6750A4), Color(0xFFEADDFF)),
    BLUE("Синий", Color(0xFF245A9B), Color(0xFFD8E8FF)),
    TEAL("Бирюзовый", Color(0xFF00676D), Color(0xFFC0EFF0)),
    BURGUNDY("Бордовый", Color(0xFF872C46), Color(0xFFFFD9E1)),
    PINK("Розовый", Color(0xFF963A72), Color(0xFFFFD8EB)),
    ORANGE("Оранжевый", Color(0xFF984700), Color(0xFFFFDFC7)),
    GRAPHITE("Графитовый", Color(0xFF49535D), Color(0xFFE0E6EC));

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
    AlertDialog(onDismissRequest = close, title = { Text("Настройки") }, text = {
        Column {
            Text("Цвет приложения", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Accent.values().forEach { option ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = option == accent, role = Role.RadioButton, onClick = { choose(option) }),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(24.dp).background(option.ink, CircleShape))
                        Text(option.label, Modifier.weight(1f))
                        RadioButton(selected = option == accent, onClick = null)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Готово") } })
}
