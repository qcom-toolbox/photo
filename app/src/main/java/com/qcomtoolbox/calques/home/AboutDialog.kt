package com.qcomtoolbox.calques.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/qcom-toolbox/photo"
private val LICENSES = listOf("licences-composants.txt", "licences-polices.txt", "Apache-2.0.txt", "OFL-1.1.txt")

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var licenses by remember { mutableStateOf(false) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    if (licenses) return LicensesDialog(onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Calques $version") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Éditeur de photos par calques, libre et sans publicité.")
                Text(
                    "Vos images restent sur votre téléphone : l'application n'a pas accès à Internet et ne collecte aucune donnée.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton({ runCatching { links.openUri(SOURCE_URL) } }) { Text("Code source et signalement de bugs") }
                TextButton({ licenses = true }) { Text("Licences") }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            LICENSES.flatMap { name -> assets.open(name).bufferedReader().use { it.readText() }.trim().split(Regex("\\n\\s*\\n")) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Licences") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Fermer") } },
    )
}
