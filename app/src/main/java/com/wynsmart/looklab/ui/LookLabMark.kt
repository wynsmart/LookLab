package com.wynsmart.looklab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

private val MarkColors = listOf(
    Color(0xFFF5C15B),
    Color(0xFFEF8E5B),
    Color(0xFFDE6788),
    Color(0xFFA58BE8),
    Color(0xFF7FA8FF),
    Color(0xFF62C8BF),
    Color(0xFF8AD166),
    Color(0xFFEFE0AE),
    Color(0xFFF6A04A),
)

@Composable
fun LookLabMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val side = size.minDimension
        drawRoundRect(
            color = Color(0xFF121419),
            size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.26f),
        )

        val padding = side * 0.20f
        val gap = side * 0.055f
        val cell = (side - padding * 2 - gap * 2) / 3f
        for (row in 0..2) {
            for (column in 0..2) {
                drawRoundRect(
                    color = MarkColors[row * 3 + column],
                    topLeft = Offset(
                        padding + column * (cell + gap),
                        padding + row * (cell + gap),
                    ),
                    size = Size(cell, cell),
                    cornerRadius = CornerRadius(cell * 0.26f),
                )
            }
        }
    }
}
