package io.github.cst1.remindr.ui.common

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class Density(val dense: Boolean) {
    val gutter: Dp get() = if (dense) 10.dp else 16.dp
    val tilePadding: Dp get() = if (dense) 12.dp else 16.dp
    val gap: Dp get() = if (dense) 8.dp else 10.dp
}

val LocalDense = compositionLocalOf { Density(false) }
