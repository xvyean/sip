package com.example.sip0.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Brand gradients tuned to the existing green / teal / orange palette so the modern
 * gradient styling stays cohesive with the rest of the app.
 */
val BrandGreenGradient = listOf(Color(0xFF1F5346), Color(0xFF2C7A68), Color(0xFF2F6F83))
val BrandOrangeGradient = listOf(Color(0xFFD3781F), Color(0xFFB85C1B))
val ScreenBackgroundGradient = listOf(Color(0xFFF5F1E9), Color(0xFFE7F0EB))

fun brandHeroBrush(): Brush = Brush.linearGradient(BrandGreenGradient)

fun screenBackgroundBrush(): Brush = Brush.verticalGradient(ScreenBackgroundGradient)

/** A filled call-to-action button with a brand gradient background. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradient: List<Color> = BrandGreenGradient
) {
    val shape = RoundedCornerShape(16.dp)
    val brush = if (enabled) {
        Brush.linearGradient(gradient)
    } else {
        Brush.linearGradient(gradient.map { it.copy(alpha = 0.35f) })
    }
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(brush)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
