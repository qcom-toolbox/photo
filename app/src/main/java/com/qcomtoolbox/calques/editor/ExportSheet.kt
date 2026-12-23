package com.qcomtoolbox.calques.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.data.ExportFormat
import com.qcomtoolbox.calques.data.ExportOptions
import com.qcomtoolbox.calques.model.Document
import com.qcomtoolbox.calques.ui.LabeledSlider
import com.qcomtoolbox.calques.ui.Pill
import com.qcomtoolbox.calques.ui.ScrollingRow
import com.qcomtoolbox.calques.ui.SectionLabel
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(doc: Document, onDismiss: () -> Unit, onExport: (ExportOptions, Boolean) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { ExportOptionsContent(doc, onExport) }
}

@Composable
fun ExportOptionsContent(doc: Document, onExport: (ExportOptions, Boolean) -> Unit) {
    var format by rememberSaveable { mutableStateOf(ExportFormat.PNG) }
    var quality by rememberSaveable { mutableFloatStateOf(92f) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    val isPsd = format == ExportFormat.PSD
    val options = ExportOptions(format, quality.roundToInt(), if (isPsd) 1f else scale)

    Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Exporter", Modifier.padding(start = 20.dp), style = MaterialTheme.typography.titleLarge)
        ScrollingRow(spacing = 8.dp) { ExportFormat.entries.forEach { f -> Pill(f.label, f == format) { format = f } } }
        SectionLabel(
            when (format) {
                ExportFormat.PNG -> "Sans perte, garde la transparence."
                ExportFormat.JPEG -> "Fichier léger, sans transparence."
                ExportFormat.WEBP -> "Très léger, garde la transparence."
                ExportFormat.PSD -> "Garde tous les calques, pour Photoshop, Photopea, GIMP… ou pour reprendre ici, textes et vecteurs compris."
            },
        )
        if (!isPsd) {
            val largest = max(doc.width, doc.height)
            ScrollingRow(spacing = 8.dp) {
                for (s in listOf(0.5f, 1f, 2f, 3f)) if (s <= 1f || largest * s <= MAX_CANVAS_SIDE) {
                    Pill("${(doc.width * s).roundToInt()} × ${(doc.height * s).roundToInt()}", scale == s) { scale = s }
                }
            }
        }
        if (format == ExportFormat.JPEG || format == ExportFormat.WEBP) {
            LabeledSlider("Qualité", quality, { quality = it }, range = 40f..100f, display = { "${it.roundToInt()}" })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton({ onExport(options, true) }, Modifier.weight(1f)) {
                Icon(Icons.Rounded.Share, null, Modifier.padding(end = 8.dp))
                Text("Partager")
            }
            Button({ onExport(options, false) }, Modifier.weight(1f)) {
                Icon(Icons.Rounded.Download, null, Modifier.padding(end = 8.dp))
                Text("Enregistrer")
            }
        }
    }
}
