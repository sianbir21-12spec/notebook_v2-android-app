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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlin.math.abs
import kotlin.random.Random

private enum class SnakeDir(val dx: Int, val dy: Int) {
    UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0);

    fun isOpposite(other: SnakeDir): Boolean = dx + other.dx == 0 && dy + other.dy == 0
}

@Composable
fun SnakeGameView(
    bestScore: Int,
    onScoreChange: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
    onRestartRun: () -> Unit,
    onShareScore: (Int) -> Unit
) {
    val palette = LocalCampusPalette.current
    val gridSize = 18

    var snake by remember { mutableStateOf(listOf(8 to 9, 7 to 9, 6 to 9)) }
    var dir by remember { mutableStateOf(SnakeDir.RIGHT) }
    var pendingDir by remember { mutableStateOf(SnakeDir.RIGHT) }
    var food by remember { mutableStateOf(13 to 9) }
    var score by remember { mutableIntStateOf(0) }
    var gameOver by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(true) }

    fun spawnFood(body: List<Pair<Int, Int>>): Pair<Int, Int> {
        val occupied = body.toSet()
        val free = buildList {
            for (x in 0 until gridSize) for (y in 0 until gridSize) {
                if ((x to y) !in occupied) add(x to y)
            }
        }
        return if (free.isEmpty()) 0 to 0 else free[Random.nextInt(free.size)]
    }

    fun resetGame() {
        val initial = listOf(8 to 9, 7 to 9, 6 to 9)
        snake = initial
        dir = SnakeDir.RIGHT
        pendingDir = SnakeDir.RIGHT
        food = spawnFood(initial)
        score = 0
        gameOver = false
        running = true
        onRestartRun()
    }

    LaunchedEffect(running, gameOver) {
        while (running && !gameOver) {
            delay((155L - (score * 2L)).coerceAtLeast(75L))
            if (!pendingDir.isOpposite(dir)) {
                dir = pendingDir
            }
            val head = snake.first()
            val next = (head.first + dir.dx) to (head.second + dir.dy)
            if (next.first !in 0 until gridSize || next.second !in 0 until gridSize || next in snake.dropLast(1)) {
                gameOver = true
                onGameOver(score)
            } else {
                val ate = next == food
                val updated = if (ate) listOf(next) + snake else listOf(next) + snake.dropLast(1)
                snake = updated
                if (ate) {
                    score += 10
                    onScoreChange(score)
                    food = spawnFood(updated)
                }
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
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF060B16))
                .border(1.5.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectDragGestures { _, dragAmount ->
                        val nextDir = if (abs(dragAmount.x) > abs(dragAmount.y)) {
                            if (dragAmount.x > 0) SnakeDir.RIGHT else SnakeDir.LEFT
                        } else {
                            if (dragAmount.y > 0) SnakeDir.DOWN else SnakeDir.UP
                        }
                        if (!nextDir.isOpposite(dir)) pendingDir = nextDir
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val cellW = size.width / gridSize
                val cellH = size.height / gridSize
                for (i in 0..gridSize) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.04f),
                        start = Offset(i * cellW, 0f),
                        end = Offset(i * cellW, size.height)
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.04f),
                        start = Offset(0f, i * cellH),
                        end = Offset(size.width, i * cellH)
                    )
                }
                // Food
                drawCircle(
                    color = Color(0xFFF43F5E),
                    radius = cellW * 0.38f,
                    center = Offset((food.first + 0.5f) * cellW, (food.second + 0.5f) * cellH)
                )
                // Snake
                snake.forEachIndexed { idx, (gx, gy) ->
                    val segColor = if (idx == 0) Color(0xFF34D399) else Color(0xFF10B981)
                    drawRoundRect(
                        color = segColor,
                        topLeft = Offset(gx * cellW + 1.5f, gy * cellH + 1.5f),
                        size = Size(cellW - 3f, cellH - 3f),
                        cornerRadius = CornerRadius(cellW * 0.28f, cellH * 0.28f)
                    )
                }
            }

            if (gameOver) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Game Over!", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text("Score: $score", style = MaterialTheme.typography.titleMedium, color = Color(0xFF34D399))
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

        Spacer(modifier = Modifier.height(12.dp))

        // Mobile Touch D-Pad
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledTonalIconButton(
                onClick = { if (!SnakeDir.UP.isOpposite(dir)) pendingDir = SnakeDir.UP },
                modifier = Modifier.size(48.dp).clip(CircleShape)
            ) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                FilledTonalIconButton(
                    onClick = { if (!SnakeDir.LEFT.isOpposite(dir)) pendingDir = SnakeDir.LEFT },
                    modifier = Modifier.size(48.dp).clip(CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Move left")
                }
                FilledTonalIconButton(
                    onClick = { if (!SnakeDir.RIGHT.isOpposite(dir)) pendingDir = SnakeDir.RIGHT },
                    modifier = Modifier.size(48.dp).clip(CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Move right")
                }
            }
            FilledTonalIconButton(
                onClick = { if (!SnakeDir.DOWN.isOpposite(dir)) pendingDir = SnakeDir.DOWN },
                modifier = Modifier.size(48.dp).clip(CircleShape)
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down")
            }
        }
    }
}
