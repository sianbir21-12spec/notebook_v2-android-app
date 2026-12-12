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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalCampusPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

private data class SpaceBullet(val x: Float, val y: Float)
private data class SpaceEnemy(val x: Float, val y: Float, val radius: Float, val speed: Float, val isBossy: Boolean)

@Composable
fun SpaceDefenderView(
    bestScore: Int,
    onScoreChange: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
    onRestartRun: () -> Unit,
    onShareScore: (Int) -> Unit
) {
    val palette = LocalCampusPalette.current

    var shipX by remember { mutableFloatStateOf(0.5f) }
    var bullets by remember { mutableStateOf(emptyList<SpaceBullet>()) }
    var enemies by remember { mutableStateOf(emptyList<SpaceEnemy>()) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var gameOver by remember { mutableStateOf(false) }

    val stars = remember {
        List(36) { Triple(Random.nextFloat(), Random.nextFloat(), 1f + Random.nextFloat() * 2f) }
    }

    fun resetGame() {
        shipX = 0.5f
        bullets = emptyList()
        enemies = emptyList()
        score = 0
        lives = 3
        gameOver = false
        onRestartRun()
    }

    LaunchedEffect(gameOver) {
        var tick = 0
        while (!gameOver) {
            delay(32L)
            tick++
            // Auto-fire every 8 ticks (~250ms)
            if (tick % 8 == 0) {
                bullets = bullets + SpaceBullet(shipX, 0.86f)
            }
            // Spawn asteroids/invaders
            val spawnRate = (26 - (score / 40)).coerceAtLeast(10)
            if (tick % spawnRate == 0) {
                enemies = enemies + SpaceEnemy(
                    x = 0.08f + Random.nextFloat() * 0.84f,
                    y = -0.05f,
                    radius = if (Random.nextFloat() > 0.78f) 0.048f else 0.036f,
                    speed = 0.0055f + Random.nextFloat() * 0.004f + (score * 0.000015f),
                    isBossy = Random.nextBoolean()
                )
            }

            val movedBullets = bullets.map { it.copy(y = it.y - 0.028f) }.filter { it.y > -0.05f }
            val movedEnemies = enemies.map { it.copy(y = it.y + it.speed) }

            val hitEnemyIndices = mutableSetOf<Int>()
            val hitBulletIndices = mutableSetOf<Int>()

            movedBullets.forEachIndexed { bIdx, b ->
                movedEnemies.forEachIndexed { eIdx, e ->
                    if (eIdx !in hitEnemyIndices && abs(b.x - e.x) < e.radius + 0.02f && abs(b.y - e.y) < e.radius + 0.025f) {
                        hitBulletIndices.add(bIdx)
                        hitEnemyIndices.add(eIdx)
                        score += 15
                        onScoreChange(score)
                    }
                }
            }

            val survivingEnemies = mutableListOf<SpaceEnemy>()
            movedEnemies.forEachIndexed { idx, e ->
                if (idx !in hitEnemyIndices) {
                    val hitPlayer = e.y >= 0.86f && abs(e.x - shipX) < (e.radius + 0.045f)
                    if (hitPlayer || e.y > 1.03f) {
                        if (!gameOver) {
                            lives -= 1
                            if (lives <= 0) {
                                gameOver = true
                                onGameOver(score)
                            }
                        }
                    } else {
                        survivingEnemies.add(e)
                    }
                }
            }

            bullets = movedBullets.filterIndexed { idx, _ -> idx !in hitBulletIndices }
            enemies = survivingEnemies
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
                .aspectRatio(0.82f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF040712))
                .border(1.5.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        shipX = (shipX + dragAmount.x / size.width).coerceIn(0.08f, 0.92f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                stars.forEach { (sx, sy, r) ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.45f),
                        radius = (size.width * 0.0032f) * r,
                        center = Offset(sx * size.width, sy * size.height)
                    )
                }

                // Bullets scaled proportionally to arena dimensions
                val bulletW = size.width * 0.014f
                val bulletH = size.height * 0.032f
                bullets.forEach { b ->
                    drawRect(
                        color = Color(0xFF38BDF8),
                        topLeft = Offset(b.x * size.width - bulletW / 2f, b.y * size.height - bulletH / 2f),
                        size = Size(bulletW, bulletH)
                    )
                }

                // Enemies
                enemies.forEach { e ->
                    val cx = e.x * size.width
                    val cy = e.y * size.height
                    val r = e.radius * size.width
                    drawCircle(
                        color = if (e.isBossy) Color(0xFFA855F7) else Color(0xFFF97316),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.35f),
                        radius = r * 0.4f,
                        center = Offset(cx - r * 0.25f, cy - r * 0.2f)
                    )
                }

                // Player Starfighter scaled to match collision hitbox (~0.045f)
                val px = shipX * size.width
                val py = 0.90f * size.height
                val shipHalfW = size.width * 0.046f
                val shipHalfH = size.height * 0.038f
                val shipPath = Path().apply {
                    moveTo(px, py - shipHalfH)
                    lineTo(px + shipHalfW, py + shipHalfH * 0.85f)
                    lineTo(px, py + shipHalfH * 0.35f)
                    lineTo(px - shipHalfW, py + shipHalfH * 0.85f)
                    close()
                }
                drawPath(shipPath, color = Color(0xFF6366F1))
            }

            if (gameOver) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.84f))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Fleet Defeated!", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text("Score: $score", style = MaterialTheme.typography.titleMedium, color = Color(0xFF38BDF8))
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
            text = "Drag horizontally anywhere on the screen to steer (auto-fire enabled)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
