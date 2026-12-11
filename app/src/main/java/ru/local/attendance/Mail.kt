package ru.local.attendance

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns

internal data class MailTemplate(val subject: String, val body: String)
internal data class MailApp(val packageName: String, val label: String)

internal class MailSettings(context: Context, prefsName: String = "report_mail") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    fun addresses(): List<String> = prefs.getStringSet("addresses", emptySet()).orEmpty().sortedBy { it.lowercase() }
    fun remember(address: String) {
        val saved = addresses().filterNot { it.equals(address, ignoreCase = true) }.toSet() + address
        prefs.edit().putStringSet("addresses", saved).apply()
    }

    fun remove(address: String) {
        prefs.edit().putStringSet("addresses", addresses().toSet() - address).apply()
    }

    fun template() = MailTemplate(prefs.getString("subject", "").orEmpty(), prefs.getString("body", "").orEmpty())
    fun save(template: MailTemplate) {
        prefs.edit().putString("subject", template.subject).putString("body", template.body).apply()
    }
}

internal fun validAddress(input: String): Boolean = Patterns.EMAIL_ADDRESS.matcher(input.trim()).matches()

internal fun mailApps(context: Context): List<MailApp> {
    val manager = context.packageManager
    val mailto = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
    val emailPackages = manager.queryIntentActivities(mailto, 0).mapTo(HashSet()) { it.activityInfo.packageName }
    val attachment = Intent(Intent.ACTION_SEND).setType(WordReport.MIME)
    return manager.queryIntentActivities(attachment, 0)
        .filter { it.activityInfo.packageName in emailPackages }
        .distinctBy { it.activityInfo.packageName }
        .map { MailApp(it.activityInfo.packageName, it.loadLabel(manager).toString()) }
        .sortedBy { it.label }
}

internal fun mailIntent(file: ReportFile, recipient: String, subject: String, body: String, packageName: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        setType(WordReport.MIME)
        setPackage(packageName)
        putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient.trim()))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        putExtra(Intent.EXTRA_STREAM, file.uri)
        clipData = ClipData.newRawUri(file.name, file.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
