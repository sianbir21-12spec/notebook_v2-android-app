package com.example.ui.arcade

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalCampusPalette
import kotlinx.coroutines.delay
import kotlin.random.Random

private data class CampusPillar(val x: Float, val gapCenterY: Float, val scored: Boolean = false)

@Composable
fun FlappyCampusView(
    bestScore: Int,
    onScoreChange: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
    onRestartRun: () -> Unit,
    onShareScore: (Int) -> Unit
) {
    val palette = LocalCampusPalette.current

    var birdY by remember { mutableFloatStateOf(0.45f) }
    var birdVel by remember { mutableFloatStateOf(0f) }
    var pillars by remember { mutableStateOf(emptyList<CampusPillar>()) }
    var score by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var gameOver by remember { mutableStateOf(false) }

    val gapHalf = 0.145f
    val birdX = 0.25f
    val birdR = 0.032f

    fun flap() {
        if (gameOver) return
        if (!started) started = true
        birdVel = -0.0175f
    }

    fun resetGame() {
        birdY = 0.45f
        birdVel = 0f
        pillars = emptyList()
        score = 0
        started = false
        gameOver = false
        onRestartRun()
    }

    LaunchedEffect(started, gameOver) {
        var tick = 0
        while (started && !gameOver) {
            delay(28L)
            tick++
            birdVel = (birdVel + 0.00115f).coerceAtMost(0.025f)
            birdY += birdVel

            if (tick % 48 == 1) {
                pillars = pillars + CampusPillar(
                    x = 1.08f,
                    gapCenterY = 0.25f + Random.nextFloat() * 0.50f
                )
            }

            var crashed = birdY - birdR < 0f || birdY + birdR > 0.96f
            val updated = pillars.mapNotNull { p ->
                val nx = p.x - 0.0085f
                if (nx < -0.14f) return@mapNotNull null

                val inXRange = birdX + birdR > nx && birdX - birdR < nx + 0.11f
                if (inXRange && (birdY - birdR < p.gapCenterY - gapHalf || birdY + birdR > p.gapCenterY + gapHalf)) {
                    crashed = true
                }
                val justScored = !p.scored && nx + 0.055f < birdX
                if (justScored) {
                    score += 1
                    onScoreChange(score)
                }
                p.copy(x = nx, scored = p.scored || justScored)
            }
            pillars = updated
            if (crashed) {
                gameOver = true
                onGameOver(score)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Score: $score", style = MaterialTheme.typography.titleLarge)
            Text(
                "Best: ${maxOf(bestScore, score)}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .aspectRatio(0.85f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0A1628))
                .border(1.5.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectTapGestures { flap() }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Textbook pillars
                pillars.forEach { p ->
                    val px = p.x * size.width
                    val pw = 0.11f * size.width
                    val topH = ((p.gapCenterY - gapHalf) * size.height).coerceAtLeast(0f)
                    val bottomY = (p.gapCenterY + gapHalf) * size.height
                    drawRoundRect(
                        color = Color(0xFF10B981),
                        topLeft = Offset(px, 0f),
                        size = Size(pw, topH),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                    drawRoundRect(
                        color = Color(0xFF10B981),
                        topLeft = Offset(px, bottomY),
                        size = Size(pw, (size.height - bottomY).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                }

                // Ground strip
                drawRect(
                    color = Color(0xFF1E293B),
                    topLeft = Offset(0f, size.height * 0.96f),
                    size = Size(size.width, size.height * 0.04f)
                )

                // Bird
                val bx = birdX * size.width
                val by = birdY * size.height
                val br = birdR * size.width
                drawCircle(color = Color(0xFFFBBF24), radius = br, center = Offset(bx, by))
                drawCircle(color = Color.Black, radius = br * 0.22f, center = Offset(bx + br * 0.35f, by - br * 0.2f))
            }

            if (!started && !gameOver) {
                Text(
                    text = "Tap anywhere to fly!",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            if (gameOver) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.84f))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Crashed!", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text("Score: $score", style = MaterialTheme.typography.titleMedium, color = Color(0xFFFBBF24))
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::resetGame) { Text("Play Again") }
                        if (score > 0) {
                            OutlinedButton(onClick = { onShareScore(score) }) { Text("Share") }
                        }
                    }
                }
            }
        }
    }
}
