package com.example.ui.arcade

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ArcadeScoreEntry
import com.example.data.preferences.ArcadeHighScores
import com.example.ui.chat.ChatViewModel
import com.example.ui.components.CampusAvatar
import com.example.ui.theme.LocalCampusPalette

private enum class ClassicGame(
    val key: String,
    val title: String,
    val emoji: String,
    val description: String
) {
    SNAKE("snake", "Classic Snake", "🐍", "Eat glowing apples, grow longer, and dodge the walls."),
    SPACE("space", "Space Defender", "🚀", "Pilot your starfighter and blast incoming asteroid waves."),
    FLAPPY("flappy", "Flappy Campus", "🐤", "Tap to weave past towering textbook pillars."),
    BRICK("brick", "Brick Breaker", "🧱", "Bounce the ball off your paddle to shatter brick rows.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArcadeScreen(
    viewModel: ChatViewModel,
    onBackToChat: () -> Unit
) {
    val palette = LocalCampusPalette.current
    val highScores by viewModel.arcadeHighScores.collectAsStateWithLifecycle()
    val leaderboards by viewModel.arcadeLeaderboards.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var activeGame by remember { mutableStateOf<ClassicGame?>(null) }
    var latestScore by remember { mutableIntStateOf(0) }
    var bestBeforeRun by remember { mutableIntStateOf(0) }
    var gameSessionStartMs by remember { mutableLongStateOf(0L) }
    var selectedHubTab by remember { mutableIntStateOf(0) }
    var selectedLeaderboardGame by remember { mutableStateOf(ClassicGame.SNAKE) }

    BackHandler(enabled = true) {
        if (activeGame != null) {
            activeGame = null
        } else {
            onBackToChat()
        }
    }

    fun bestFor(game: ClassicGame, scores: ArcadeHighScores): Int = when (game) {
        ClassicGame.SNAKE -> scores.snake
        ClassicGame.SPACE -> scores.space
        ClassicGame.FLAPPY -> scores.flappy
        ClassicGame.BRICK -> scores.brick
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (activeGame != null) activeGame = null else onBackToChat()
                        },
                        modifier = Modifier.testTag("arcade_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        text = activeGame?.let { "${it.emoji} ${it.title}" }
                            ?: stringResource(R.string.campus_arcade_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    val current = activeGame
                    if (current != null && latestScore > 0) {
                        Button(
                            onClick = {
                                viewModel.shareArcadeScoreToChat(
                                    gameTitle = current.title,
                                    gameEmoji = current.emoji,
                                    score = latestScore,
                                    isNewBest = latestScore > bestBeforeRun && latestScore > 0
                                )
                                onBackToChat()
                            },
                            modifier = Modifier.padding(end = 8.dp).testTag("arcade_share_score_button")
                        ) {
                            Text("Share Score")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        val runningGame = activeGame
        if (runningGame != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
            ) {
                val best = bestFor(runningGame, highScores)
                val onScoreChange: (Int) -> Unit = { sc ->
                    latestScore = sc
                }
                val onGameOver: (Int) -> Unit = { finalScore ->
                    latestScore = finalScore
                    val elapsedMs = (System.currentTimeMillis() - gameSessionStartMs).coerceAtLeast(0L)
                    viewModel.recordArcadeScore(runningGame.key, finalScore, elapsedMs)
                }
                val onRestartRun: () -> Unit = {
                    latestScore = 0
                    bestBeforeRun = bestFor(runningGame, highScores)
                    gameSessionStartMs = System.currentTimeMillis()
                }
                val onShare: (Int) -> Unit = { sc ->
                    viewModel.shareArcadeScoreToChat(
                        gameTitle = runningGame.title,
                        gameEmoji = runningGame.emoji,
                        score = sc,
                        isNewBest = sc > bestBeforeRun && sc > 0
                    )
                    onBackToChat()
                }
                when (runningGame) {
                    ClassicGame.SNAKE -> SnakeGameView(best, onScoreChange, onGameOver, onRestartRun, onShare)
                    ClassicGame.SPACE -> SpaceDefenderView(best, onScoreChange, onGameOver, onRestartRun, onShare)
                    ClassicGame.FLAPPY -> FlappyCampusView(best, onScoreChange, onGameOver, onRestartRun, onShare)
                    ClassicGame.BRICK -> BrickBreakerView(best, onScoreChange, onGameOver, onRestartRun, onShare)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                TabRow(
                    selectedTabIndex = selectedHubTab,
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Tab(
                        selected = selectedHubTab == 0,
                        onClick = { selectedHubTab = 0 },
                        text = { Text("Classic Games") },
                        icon = { Icon(Icons.Rounded.SportsEsports, contentDescription = null) },
                        modifier = Modifier.testTag("arcade_games_tab")
                    )
                    Tab(
                        selected = selectedHubTab == 1,
                        onClick = { selectedHubTab = 1 },
                        text = { Text("Global Top 10") },
                        icon = { Icon(Icons.Rounded.EmojiEvents, contentDescription = null) },
                        modifier = Modifier.testTag("arcade_leaderboard_tab")
                    )
                }

                if (selectedHubTab == 0) {
                    val filtered = ClassicGame.entries.filter {
                        searchQuery.isBlank() ||
                            it.title.contains(searchQuery, ignoreCase = true) ||
                            it.description.contains(searchQuery, ignoreCase = true)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            placeholder = { Text("Search classic games…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("arcade_search_input")
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "Classic In-Built Retro Games (${filtered.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 240.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.key }) { game ->
                                val best = bestFor(game, highScores)
                                Surface(
                                    color = palette.surfaceElevated,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(18.dp))
                                        .clickable {
                                            latestScore = 0
                                            bestBeforeRun = best
                                            gameSessionStartMs = System.currentTimeMillis()
                                            activeGame = game
                                        }
                                        .testTag("arcade_card_${game.key}")
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = game.emoji, fontSize = 26.sp)
                                            }
                                            Surface(
                                                color = palette.surfaceCard,
                                                shape = RoundedCornerShape(999.dp)
                                            ) {
                                                Text(
                                                    text = "Best: $best",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = game.title,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = game.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        Spacer(modifier = Modifier.height(14.dp))
                                        Button(
                                            onClick = {
                                                latestScore = 0
                                                bestBeforeRun = best
                                                gameSessionStartMs = System.currentTimeMillis()
                                                activeGame = game
                                            },
                                            modifier = Modifier.fillMaxWidth().height(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Play Now")
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LeaderboardView(
                        selectedGame = selectedLeaderboardGame,
                        entries = leaderboards[selectedLeaderboardGame.key].orEmpty(),
                        onSelectGame = { selectedLeaderboardGame = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun LeaderboardView(
    selectedGame: ClassicGame,
    entries: List<ArcadeScoreEntry>,
    onSelectGame: (ClassicGame) -> Unit
) {
    val palette = LocalCampusPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ClassicGame.entries.size) { idx ->
                val g = ClassicGame.entries[idx]
                FilterChip(
                    selected = g == selectedGame,
                    onClick = { onSelectGame(g) },
                    label = { Text("${g.emoji} ${g.title}") }
                )
            }
        }

        Text(
            text = "Top 10 Global Scores • ${selectedGame.title}",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = "Firestore enforces duration (>=3s), score ceilings, and monotonic improvements; tamper-proof verification requires external server replay checks.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No scores posted for ${selectedGame.title} yet. Play a round to claim #1!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(entries, key = { _, e -> "${e.gameKey}_${e.uid}" }) { idx, entry ->
                    Surface(
                        color = palette.surfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "#${idx + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (idx == 0) palette.studyingAmber else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(36.dp)
                            )
                            CampusAvatar(
                                name = entry.playerName,
                                pictureUrl = entry.playerPicture,
                                size = 36.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.playerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${(entry.durationMs / 1000L)}s run",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${entry.score} pts",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
