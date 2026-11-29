package com.ikanasinn.stikerin.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme

/** Checkerboard behind transparent sticker previews. */
@Composable
fun Modifier.checkerboard(cell: Dp = 10.dp): Modifier {
    val colors = StikerinTheme.extraColors
    return this
        .background(colors.checkerLight)
        .drawBehind {
            val cellPx = cell.toPx()
            val cols = (size.width / cellPx).toInt() + 1
            val rows = (size.height / cellPx).toInt() + 1
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    if ((row + col) % 2 == 1) {
                        drawRect(
                            color = colors.checkerDark,
                            topLeft = Offset(col * cellPx, row * cellPx),
                            size = Size(cellPx, cellPx),
                        )
                    }
                }
            }
        }
}
