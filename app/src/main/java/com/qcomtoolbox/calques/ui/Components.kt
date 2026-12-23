package com.qcomtoolbox.calques.ui

import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Damier signalant la transparence. */
@Composable
fun rememberCheckerboard(cell: Dp = 8.dp): Brush {
    val px = with(LocalDensity.current) { cell.roundToPx() }
    return remember(px) {
        val dark = 0xFF24292B.toInt()
        val light = 0xFF31383A.toInt()
        val bitmap = android.graphics.Bitmap.createBitmap(px * 2, px * 2, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until px * 2) for (x in 0 until px * 2) bitmap.setPixel(x, y, if ((x < px) == (y < px)) light else dark)
        ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }
}

/** Bouton icône + libellé de la barre d'outils. */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    iconModifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = when {
        !enabled -> tint.copy(alpha = 0.35f)
        selected -> MaterialTheme.colorScheme.primary
        else -> tint
    }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
            .widthIn(min = 68.dp)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, iconModifier.size(24.dp), tint = color)
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
fun ScrollingRow(modifier: Modifier = Modifier, spacing: Dp = 4.dp, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun Pill(label: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = if (selected) scheme.onPrimary else scheme.onSurface
    Row(
        modifier
            .clip(CircleShape)
            .background(if (selected) scheme.primary else scheme.surfaceContainerHighest)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), tint = color) }
        Text(label, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Curseur avec libellé et valeur ; toucher la valeur rétablit [reset]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    reset: Float? = null,
    display: (Float) -> String = { "${(it * 100).roundToInt()}" },
    onFinished: () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            Modifier.width(88.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            // Un réglage qui va du négatif au positif se remplit depuis son milieu.
            track = { if (range.start < 0) CenteredTrack(value, range) else SliderDefaults.Track(it) },
        )
        Text(
            display(value),
            Modifier
                .width(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = reset != null && value != reset, onClickLabel = "Réinitialiser") {
                    reset?.let {
                        onChange(it)
                        onFinished()
                    }
                }
                .padding(vertical = 6.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
            color = if (reset != null && value != reset) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}

@Composable
private fun CenteredTrack(value: Float, range: ClosedFloatingPointRange<Float>) {
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.secondaryContainer
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        fun x(v: Float) = (v - range.start) / (range.endInclusive - range.start) * size.width
        val radius = CornerRadius(size.height / 2)
        // Même espace que la piste standard de part et d'autre de la poignée.
        val gap = 8.dp.toPx()
        val at = x(value.coerceIn(range))
        val zero = x(0f)
        if (at - gap > 0) drawRoundRect(inactive, Offset.Zero, Size(at - gap, size.height), radius)
        if (at + gap < size.width) drawRoundRect(inactive, Offset(at + gap, 0f), Size(size.width - at - gap, size.height), radius)
        val from = if (at > zero) zero else at + gap
        val to = if (at > zero) at - gap else zero
        if (to > from) drawRect(active, Offset(from, 0f), Size(to - from, size.height))
    }
}

private val SWATCHES = listOf(
    0xFFFFFFFF, 0xFF101314, 0xFF7C8789, 0xFFFF5C5C, 0xFFFF9F45, 0xFFFFDD3C, 0xFFC8F169, 0xFF3ECF8E,
    0xFF38C6F4, 0xFF3B5BE8, 0xFF9B6BFF, 0xFFFF73B4, 0xFF8B5A3C, 0xFFF5DCC2,
).map { it.toInt() }

/** Choix rapide d'une couleur ; [allowNone] ajoute l'option « aucune ». */
@Composable
fun ColorRow(
    color: Int?,
    onPick: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    allowNone: Boolean = false,
    onEyedropper: (() -> Unit)? = null,
) {
    var custom by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    ScrollingRow(modifier, spacing = 8.dp) {
        if (allowNone) {
            Dot(selected = color == null, label = "Aucune", onClick = { onPick(null) }, background = scheme.surfaceContainerHighest) {
                Icon(Icons.Rounded.Block, null, Modifier.size(20.dp))
            }
        }
        val rainbow = Brush.sweepGradient(List(7) { Color.hsv(it * 60f % 360, 0.8f, 1f) })
        Dot(selected = color != null && color !in SWATCHES, label = "Couleur personnalisée", onClick = { custom = true }, brush = rainbow) {
            if (color != null && color !in SWATCHES) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color(color)))
            }
        }
        onEyedropper?.let {
            Dot(selected = false, label = "Pipette", onClick = it, background = scheme.surfaceContainerHighest) {
                Icon(Icons.Rounded.Colorize, null, Modifier.size(20.dp))
            }
        }
        for (c in SWATCHES) {
            Dot(selected = c == color, label = "#%06X".format(c and 0xFFFFFF), onClick = { onPick(c) }, background = Color(c))
        }
    }
    if (custom) {
        ColorDialog(color ?: 0xFFFF5C5C.toInt(), onDismiss = { custom = false }) {
            custom = false
            onPick(it)
        }
    }
}

@Composable
private fun Dot(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    background: Color = Color.Transparent,
    brush: Brush? = null,
    content: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .border(2.dp, if (selected) scheme.primary else Color.Transparent, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(background))
            .border(1.dp, scheme.onSurface.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun ColorDialog(initial: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    var alpha by remember { mutableFloatStateOf(android.graphics.Color.alpha(initial) / 255f) }
    val color = android.graphics.Color.HSVToColor((alpha * 255).roundToInt(), floatArrayOf(hue, saturation, value))
    fun hexOf(c: Int) = "%06X".format(c and 0xFFFFFF)
    var hex by remember { mutableStateOf(hexOf(initial)) }
    fun moved() {
        hex = hexOf(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Couleur") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Canvas(
                    Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp))
                        .semantics { contentDescription = "Saturation et luminosité" }
                        .dragPosition { x, y ->
                            saturation = x
                            value = 1 - y
                            moved()
                        },
                ) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val c = Offset(saturation * size.width, (1 - value) * size.height)
                    drawCircle(Color.Black, 10.dp.toPx(), c, style = Stroke(4.dp.toPx()))
                    drawCircle(Color.White, 10.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                }
                GradientBar("Teinte", List(7) { Color.hsv(it * 60f % 360, 1f, 1f) }, hue / 360) {
                    hue = it * 360
                    moved()
                }
                GradientBar("Opacité", listOf(Color(color).copy(alpha = 0f), Color(color).copy(alpha = 1f)), alpha) { alpha = it }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(rememberCheckerboard()).background(Color(color)))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { text ->
                            hex = text.filter { it.isDigit() || it.uppercaseChar() in 'A'..'F' }.take(6).uppercase()
                            if (hex.length == 6) {
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(hex.toInt(16) or 0xFF000000.toInt(), hsv)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                            }
                        },
                        prefix = { Text("#") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(color) }) { Text("Choisir") } },
        dismissButton = { TextButton(onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun GradientBar(label: String, colors: List<Color>, position: Float, onChange: (Float) -> Unit) {
    val checker = rememberCheckerboard(5.dp)
    Canvas(
        Modifier.fillMaxWidth().height(28.dp).clip(CircleShape)
            .semantics { contentDescription = label }
            .dragPosition { x, _ -> onChange(x) },
    ) {
        drawRect(checker)
        drawRect(Brush.horizontalGradient(colors))
        val r = size.height / 2
        val x = r + position * (size.width - 2 * r)
        drawCircle(Color.Black.copy(alpha = 0.5f), r - 2.dp.toPx(), Offset(x, r), style = Stroke(5.dp.toPx()))
        drawCircle(Color.White, r - 3.dp.toPx(), Offset(x, r), style = Stroke(3.dp.toPx()))
    }
}

/** Position du doigt dans la zone, de 0 à 1 sur chaque axe. */
private fun Modifier.dragPosition(onMove: (Float, Float) -> Unit) = pointerInput(Unit) {
    fun send(p: Offset) = onMove((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        send(down.position)
        drag(down.id) {
            it.consume()
            send(it.position)
        }
    }
}

@Composable
fun TextPrompt(
    title: String,
    initial: String,
    confirm: String = "Valider",
    singleLine: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = { if (field.text.isNotBlank()) onConfirm(field.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 3,
                maxLines = if (singleLine) 1 else 8,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(submit, enabled = field.text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Annuler") } },
    )
}

/** Bordure en pointillés, pour les emplacements vides. */
fun Modifier.dashedBorder(color: Color, radius: Dp) = drawBehind {
    drawRoundRect(
        color, Offset(1f, 1f), Size(size.width - 2, size.height - 2), CornerRadius(radius.toPx()),
        style = Stroke(
            1.5.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
        ),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))
