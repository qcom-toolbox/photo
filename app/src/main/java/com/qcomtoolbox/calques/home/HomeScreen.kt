package com.qcomtoolbox.calques.home

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.MainViewModel
import com.qcomtoolbox.calques.editor.SizeDialog
import com.qcomtoolbox.calques.model.ProjectMeta
import com.qcomtoolbox.calques.ui.Danger
import com.qcomtoolbox.calques.ui.Pill
import com.qcomtoolbox.calques.ui.ScrollingRow
import com.qcomtoolbox.calques.ui.TextPrompt
import com.qcomtoolbox.calques.ui.dashedBorder
import com.qcomtoolbox.calques.ui.rememberCheckerboard
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Actions de l'accueil, séparées du modèle pour pouvoir tester l'écran seul. */
class HomeActions(
    val thumbnail: (String) -> File,
    val open: (String) -> Unit,
    val rename: (String, String) -> Unit,
    val duplicate: (ProjectMeta) -> Unit,
    val delete: (String) -> Unit,
    val pickPhoto: () -> Unit,
    val pickFile: () -> Unit,
    val createBlank: (Int, Int, Int?) -> Unit,
)

@Composable
fun HomeScreen(model: MainViewModel) {
    val photo = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::createFrom) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::createFrom) }
    val actions = remember(model) {
        HomeActions(
            model::thumbnail, { model.open(it) }, { id, name -> model.rename(id, name) }, { model.duplicate(it) }, { model.delete(it) },
            { photo.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            // Les PSD et SVG sont souvent mal typés par les gestionnaires de fichiers : on accepte tout.
            { file.launch(arrayOf("*/*")) },
            { w, h, c -> model.createBlank(w, h, c) },
        )
    }
    HomeContent(model.projects, model.busy, actions)
}

@Composable
fun HomeContent(projects: List<ProjectMeta>?, busy: Boolean, actions: HomeActions) {
    var about by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleting by remember { mutableStateOf<ProjectMeta?>(null) }
    val insets = WindowInsets.safeDrawing.asPaddingValues()

    Box(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(158.dp),
            contentPadding = PaddingValues(16.dp, insets.calculateTopPadding() + 12.dp, 16.dp, insets.calculateBottomPadding() + 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 14.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = StaggeredGridItemSpan.FullLine) { Header(projects?.size ?: 0) { about = true } }
            if (projects != null && projects.isEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine) { EmptyGallery(actions) }
            }
            items(projects.orEmpty(), key = { it.id }) { meta ->
                ProjectCard(meta, actions, Modifier.animateItem(), { renaming = meta }, { deleting = meta })
            }
        }
        if (!projects.isNullOrEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text("Nouveau projet") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = insets.calculateBottomPadding() + 16.dp),
            )
        }
        if (busy || projects == null) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (busy) 0.35f else 0f)), Alignment.Center) { CircularProgressIndicator() }
        }
    }

    if (about) AboutDialog { about = false }
    if (creating) NewProjectSheet(actions) { creating = false }
    renaming?.let { meta ->
        TextPrompt("Renommer le projet", meta.name, onDismiss = { renaming = null }) {
            renaming = null
            actions.rename(meta.id, it)
        }
    }
    deleting?.let { meta ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer ce projet ?") },
            text = { Text("« ${meta.name} » et tous ses calques seront définitivement supprimés. Les images déjà exportées restent dans votre galerie.") },
            confirmButton = {
                TextButton({
                    deleting = null
                    actions.delete(meta.id)
                }) { Text("Supprimer", color = Danger) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Header(count: Int, onAbout: () -> Unit) {
    Row(Modifier.padding(start = 4.dp, bottom = 8.dp, top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Calques", style = MaterialTheme.typography.headlineLarge)
            if (count > 0) {
                Text(
                    if (count == 1) "1 projet" else "$count projets",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onAbout) { Icon(Icons.Rounded.Info, "À propos", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun ProjectCard(meta: ProjectMeta, actions: HomeActions, modifier: Modifier, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, meta.id, meta.updatedAt) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(actions.thumbnail(meta.id).path)?.asImageBitmap() }
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onClick = { actions.open(meta.id) }, onLongClick = { menu = true }, onLongClickLabel = "Options"),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                // Les formats extrêmes sont rognés pour garder une grille équilibrée.
                .aspectRatio((meta.width / meta.height.toFloat()).coerceIn(0.6f, 1.6f))
                .background(rememberCheckerboard()),
        ) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(meta.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val age = remember(meta.updatedAt) {
                    val now = System.currentTimeMillis()
                    if (now - meta.updatedAt < DateUtils.MINUTE_IN_MILLIS) {
                        "à l'instant"
                    } else {
                        DateUtils.getRelativeTimeSpanString(meta.updatedAt, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString()
                    }
                }
                Text(
                    "${meta.layerCount} calque${if (meta.layerCount > 1) "s" else ""} · $age",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Options de ${meta.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun entry(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(label, color = color) },
                        leadingIcon = { Icon(icon, null, tint = color) },
                        onClick = {
                            menu = false
                            action()
                        },
                    )
                    entry(Icons.Rounded.DriveFileRenameOutline, "Renommer", action = onRename)
                    entry(Icons.Rounded.ContentCopy, "Dupliquer") { actions.duplicate(meta) }
                    entry(Icons.Rounded.Delete, "Supprimer", Danger, onDelete)
                }
            }
        }
    }
}

private class Preset(val label: String, val width: Int, val height: Int)

private val PRESETS = listOf(
    Preset("Carré 1:1", 1080, 1080), Preset("Portrait 4:5", 1080, 1350), Preset("Story 9:16", 1080, 1920),
    Preset("Paysage 16:9", 1920, 1080), Preset("Photo 4:3", 2048, 1536), Preset("Sticker", 512, 512),
)

@Composable
private fun EmptyGallery(actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(
            Modifier.fillMaxWidth().dashedBorder(MaterialTheme.colorScheme.outline, 24.dp).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Vos projets apparaîtront ici", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                "Ils sont enregistrés automatiquement : reprenez chaque calque quand vous voulez.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(actions.pickPhoto) {
                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.padding(end = 8.dp))
                Text("Choisir une photo")
            }
        }
        NewProjectOptions(actions, showPhoto = false) {}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewProjectSheet(actions: HomeActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Nouveau projet", Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.titleLarge)
            NewProjectOptions(actions, showPhoto = true, onDismiss)
        }
    }
}

@Composable
private fun NewProjectOptions(actions: HomeActions, showPhoto: Boolean, onChosen: () -> Unit) {
    var custom by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf<Int?>(android.graphics.Color.WHITE) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showPhoto) BigOption(Icons.Rounded.AddPhotoAlternate, "Photo", "Depuis la galerie", Modifier.weight(1f)) {
                onChosen()
                actions.pickPhoto()
            }
            BigOption(Icons.Rounded.FileOpen, "Fichier", "PSD, SVG ou image", Modifier.weight(1f)) {
                onChosen()
                actions.pickFile()
            }
        }
        Text("Toile vierge", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Fond blanc", background != null) { background = android.graphics.Color.WHITE }
            Pill("Transparent", background == null) { background = null }
        }
        ScrollingRow(spacing = 8.dp) {
            for (p in PRESETS) {
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .combinedClickable {
                            onChosen()
                            actions.createBlank(p.width, p.height, background)
                        }
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(56.dp), Alignment.Center) {
                        val ratio = p.width / p.height.toFloat()
                        Box(
                            Modifier.then(if (ratio >= 1) Modifier.fillMaxWidth() else Modifier.height(56.dp))
                                .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1)
                                .clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                        )
                    }
                    Text(p.label, style = MaterialTheme.typography.labelLarge)
                    Text("${p.width} × ${p.height}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Pill("Autres dimensions…", false, icon = Icons.Rounded.CropPortrait) { custom = true }
    }
    if (custom) SizeDialog("Nouvelle toile", 1080, 1080, "Créer", { custom = false }, offerScale = false) { w, h, _ ->
        custom = false
        onChosen()
        actions.createBlank(w, h, background)
    }
}

@Composable
private fun BigOption(icon: ImageVector, title: String, detail: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).combinedClickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, Modifier.size(30.dp).padding(bottom = 2.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
