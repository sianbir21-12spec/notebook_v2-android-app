package com.example.ui.arcade

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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

private data class BrickItem(val row: Int, val col: Int, val color: Color)

@Composable
fun BrickBreakerView(
    bestScore: Int,
    onScoreChange: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
    onRestartRun: () -> Unit,
    onShareScore: (Int) -> Unit
) {
    val palette = LocalCampusPalette.current
    val rows = 5
    val cols = 7
    val rowColors = listOf(
        Color(0xFFF43F5E),
        Color(0xFFF97316),
        Color(0xFFFBBF24),
        Color(0xFF10B981),
        Color(0xFF38BDF8)
    )

    fun initialBricks(): List<BrickItem> = buildList {
        for (r in 0 until rows) for (c in 0 until cols) {
            add(BrickItem(r, c, rowColors[r % rowColors.size]))
        }
    }

    var bricks by remember { mutableStateOf(initialBricks()) }
    var paddleX by remember { mutableFloatStateOf(0.5f) }
    var ballX by remember { mutableFloatStateOf(0.5f) }
    var ballY by remember { mutableFloatStateOf(0.75f) }
    var vx by remember { mutableFloatStateOf(0.011f) }
    var vy by remember { mutableFloatStateOf(-0.014f) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var gameOver by remember { mutableStateOf(false) }

    val paddleW = 0.24f
    val paddleY = 0.90f
    val ballR = 0.022f

    fun resetGame() {
        bricks = initialBricks()
        paddleX = 0.5f
        ballX = 0.5f
        ballY = 0.75f
        vx = 0.011f
        vy = -0.014f
        score = 0
        lives = 3
        gameOver = false
        onRestartRun()
    }

    LaunchedEffect(gameOver) {
        while (!gameOver) {
            delay(24L)
            var nx = ballX + vx
            var ny = ballY + vy
            var nvx = vx
            var nvy = vy

            if (nx - ballR < 0f) {
                nx = ballR; nvx = kotlin.math.abs(nvx)
            } else if (nx + ballR > 1f) {
                nx = 1f - ballR; nvx = -kotlin.math.abs(nvx)
            }
            if (ny - ballR < 0f) {
                ny = ballR; nvy = kotlin.math.abs(nvy)
            }

            // Paddle collision with edge radius and minimum horizontal speed to prevent vertical loops
            if (nvy > 0f && ny + ballR >= paddleY && ny - ballR <= paddleY + 0.03f &&
                nx in (paddleX - paddleW / 2f - ballR)..(paddleX + paddleW / 2f + ballR)
            ) {
                val hitOffset = ((nx - paddleX) / (paddleW / 2f)).coerceIn(-1f, 1f)
                val rawVx = hitOffset * 0.018f
                val minVx = 0.0045f
                nvx = if (kotlin.math.abs(rawVx) < minVx) {
                    if (hitOffset < 0f) -minVx else minVx
                } else {
                    rawVx
                }
                nvy = -kotlin.math.abs(nvy)
                ny = paddleY - ballR
            }

            // Brick collision using axis-of-minimum-penetration reflection
            val brickW = 1f / cols
            val brickH = 0.055f
            val topOffset = 0.08f
            var hitBrick: BrickItem? = null
            var hitBx = 0f
            var hitBy = 0f
            val bw = brickW - 0.016f
            for (b in bricks) {
                val bx = b.col * brickW + 0.008f
                val by = topOffset + b.row * (brickH + 0.01f)
                if (nx + ballR > bx && nx - ballR < bx + bw && ny + ballR > by && ny - ballR < by + brickH) {
                    hitBrick = b
                    hitBx = bx
                    hitBy = by
                    break
                }
            }
            if (hitBrick != null) {
                bricks = bricks - hitBrick
                val overlapLeft = (nx + ballR) - hitBx
                val overlapRight = (hitBx + bw) - (nx - ballR)
                val overlapTop = (ny + ballR) - hitBy
                val overlapBottom = (hitBy + brickH) - (ny - ballR)
                val minOverlapX = minOf(overlapLeft, overlapRight)
                val minOverlapY = minOf(overlapTop, overlapBottom)
                if (minOverlapX < minOverlapY) {
                    nvx = -nvx
                } else {
                    nvy = -nvy
                }
                score += 20
                if (bricks.isEmpty()) {
                    bricks = initialBricks()
                    score += 100
                    nx = paddleX
                    ny = 0.75f
                    nvx = if (nvx >= 0f) 0.011f else -0.011f
                    nvy = -0.014f
                }
                onScoreChange(score)
            }

            if (ny > 1.02f) {
                lives -= 1
                if (lives <= 0) {
                    gameOver = true
                    onGameOver(score)
                } else {
                    nx = paddleX
                    ny = 0.75f
                    nvx = 0.011f
                    nvy = -0.014f
                }
            }

            ballX = nx
            ballY = ny
            vx = nvx
            vy = nvy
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
            Text("Score: $score  •  ${"❤️".repeat(lives.coerceAtLeast(0))}", style = MaterialTheme.typography.titleMedium)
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
                .aspectRatio(0.84f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF070C18))
                .border(1.5.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        paddleX = (paddleX + dragAmount.x / size.width).coerceIn(paddleW / 2f, 1f - paddleW / 2f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val brickW = size.width / cols
                val brickH = 0.055f * size.height
                val topOffset = 0.08f * size.height
                val gap = 0.01f * size.height
                val padX = 0.008f * size.width

                bricks.forEach { b ->
                    drawRoundRect(
                        color = b.color,
                        topLeft = Offset(b.col * brickW + padX, topOffset + b.row * (brickH + gap)),
                        size = Size(brickW - padX * 2f, brickH),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                }

                // Paddle
                drawRoundRect(
                    color = Color(0xFF818CF8),
                    topLeft = Offset((paddleX - paddleW / 2f) * size.width, paddleY * size.height),
                    size = Size(paddleW * size.width, 0.026f * size.height),
                    cornerRadius = CornerRadius(12f, 12f)
                )

                // Ball
                drawCircle(
                    color = Color.White,
                    radius = ballR * size.width,
                    center = Offset(ballX * size.width, ballY * size.height)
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
                    Text("Game Over!", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text("Score: $score", style = MaterialTheme.typography.titleMedium, color = Color(0xFF818CF8))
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

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Slide your finger horizontally to control the paddle",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
