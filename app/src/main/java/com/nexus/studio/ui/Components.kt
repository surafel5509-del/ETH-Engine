package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.studio.ui.theme.NexusColors

/** Collapsible section header inside side panels. */
@Composable
fun PanelSection(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title.uppercase(),
            color = NexusColors.TextDim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
        content()
    }
}


/** Labeled slider with a live value readout. */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    modifier: Modifier = Modifier,
    format: (Float) -> String = { "%.2f".format(it) }
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = NexusColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(format(value), color = NexusColors.Text, fontSize = 11.sp)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, modifier = Modifier.fillMaxWidth())
    }
}

/** Small single-line numeric text field that commits on IME Done. */
@Composable
fun NumericField(
    label: String,
    value: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 52
) {
    val state = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("%.2f".format(value)) }
    androidx.compose.runtime.LaunchedEffect(value) {
        val parsed = state.value.toFloatOrNull()
        if (parsed == null || kotlin.math.abs(parsed - value) > 0.001f) {
            state.value = "%.2f".format(value)
        }
    }
    TextField(
        value = state.value,
        onValueChange = { state.value = it },
        label = { Text(label, fontSize = 9.sp) },
        singleLine = true,
        modifier = modifier,
        textStyle = MaterialTheme.typography.bodySmall,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = { state.value.toFloatOrNull()?.let(onCommit) }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = NexusColors.PanelHi,
            unfocusedContainerColor = NexusColors.PanelAlt,
            focusedIndicatorColor = NexusColors.Accent,
            unfocusedIndicatorColor = NexusColors.Grid
        )
    )
}

/** Three numeric fields (X/Y/Z) for a Vec3. */
@Composable
fun Vec3Row(
    label: String,
    x: Float, y: Float, z: Float,
    modifier: Modifier = Modifier,
    onCommit: (Float, Float, Float) -> Unit
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = NexusColors.TextDim, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            NumericField("X", x, { v -> onCommit(v, y, z) }, Modifier.weight(1f))
            NumericField("Y", y, { v -> onCommit(x, v, z) }, Modifier.weight(1f))
            NumericField("Z", z, { v -> onCommit(x, y, v) }, Modifier.weight(1f))
        }
    }
}

/** Toolbar toggle-ish icon button with an active-state ring. */
@Composable
fun RailButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = if (active) NexusColors.Accent else NexusColors.Text,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .then(
                if (active) Modifier.background(NexusColors.AccentSoft, RoundedCornerShape(10.dp))
                else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** Chip-style selectable button used for brushes, presets and resolution choices. */
@Composable
fun NexusChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(
                if (selected) NexusColors.AccentSoft else NexusColors.PanelAlt,
                RoundedCornerShape(8.dp)
            )
            .then(
                if (selected) Modifier.border(1.dp, NexusColors.Accent, RoundedCornerShape(8.dp)) else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            color = if (selected) NexusColors.Accent else NexusColors.Text
        )
    }
}

/** Small inline icon+label action used inside panels. */
@Composable
fun PanelButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false
) {
    Row(
        modifier = modifier
            .background(if (danger) Color(0x26E05A4F) else NexusColors.PanelAlt, RoundedCornerShape(8.dp))
            .border(1.dp, if (danger) Color(0x66E05A4F) else NexusColors.Grid, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (danger) NexusColors.Danger else NexusColors.Text,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(label, fontSize = 12.sp, color = if (danger) NexusColors.Danger else NexusColors.Text)
    }
}
