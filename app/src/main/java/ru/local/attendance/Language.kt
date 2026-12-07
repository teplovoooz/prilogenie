package ru.local.attendance

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

internal fun Context.interfaceLanguage(): String =
    getSharedPreferences("appearance", Context.MODE_PRIVATE).getString("language", "ru") ?: "ru"

internal fun Context.localizedInterface(): Context {
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(interfaceLanguage()))
    return createConfigurationContext(configuration)
}

internal class MessageError(val resource: Int) : IllegalArgumentException()
internal fun Exception.description(context: Context, fallback: Int): String =
    if (this is MessageError) context.getString(resource) else context.getString(fallback)
