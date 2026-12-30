package com.livreiptv.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Modificador reutilizável para navegação com controle remoto (D-pad / TV Stick / TV Box).
 * Aplica escala suave + borda branca destacada quando o elemento recebe foco.
 *
 * Importante: NÃO adiciona um segundo nó focável quando [onClick] é nulo (ex.: botões
 * Material que já possuem clique/foco próprios). Quando [onClick] é informado, usa
 * apenas o `clickable` (que já é focável e responde ao OK do controle em um único toque).
 */
fun Modifier.tvFocusable(
    shape: Shape = RoundedCornerShape(16.dp),
    focusedBorderColor: Color = Color.White,
    focusedBorderWidth: Dp = 3.dp,
    focusedScale: Float = 1.035f,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tv_focus_scale"
    )

    this
        .scale(scale)
        .onFocusChanged {
            isFocused = it.isFocused
            onFocusChange?.invoke(it.isFocused)
        }
        .border(
            width = if (isFocused) focusedBorderWidth else 0.dp,
            color = if (isFocused) focusedBorderColor else Color.Transparent,
            shape = shape
        )
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
}
