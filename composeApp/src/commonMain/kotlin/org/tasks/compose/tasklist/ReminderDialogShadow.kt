package org.tasks.compose.tasklist

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

internal fun Modifier.reminderDialogShadow(shape: Shape) = dropShadow(
    shape, Shadow(radius = 65.dp, color = Color(0x33000000), offset = DpOffset(0.dp, 18.dp)),
)
