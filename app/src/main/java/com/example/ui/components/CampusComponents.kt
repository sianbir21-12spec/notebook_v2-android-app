package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.PresenceState
import com.example.data.model.ResolvedPresence
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.UserStatus
import com.example.ui.theme.LocalCampusPalette
import com.example.util.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CampusImage(
    source: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    if (source.startsWith("data:image")) {
        val imageBitmap by produceState<ImageBitmap?>(initialValue = null, source) {
            value = withContext(Dispatchers.Default) {
                ImageUtils.decodeDataUriToBitmap(source)?.asImageBitmap()
            }
        }
        val bmp = imageBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale
            )
        } else {
            Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        }
    } else {
        AsyncImage(
            model = source,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    }
}

@Composable
fun CampusAvatar(
    name: String,
    pictureUrl: String,
    status: UserStatus? = null,
    presenceState: PresenceState? = null,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalCampusPalette.current
    Box(modifier = modifier.size(size)) {
        if (pictureUrl.isNotBlank()) {
            CampusImage(
                source = pictureUrl,
                contentDescription = "$name avatar",
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1).uppercase().ifBlank { "S" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        val dotColor = when {
            presenceState != null -> when (presenceState) {
                PresenceState.ONLINE -> palette.onlineGreen
                PresenceState.INACTIVE -> palette.inactiveAmber
                PresenceState.AWAY -> palette.awaySlate
                PresenceState.OFFLINE -> palette.offlineGray
            }
            status != null -> when (status) {
                UserStatus.ONLINE -> palette.onlineGreen
                UserStatus.STUDYING -> palette.studyingAmber
                UserStatus.AWAY -> palette.awaySlate
            }
            else -> null
        }

        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size((size * 0.30f).coerceAtLeast(10.dp))
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun RoleBadge(role: UserRole, modifier: Modifier = Modifier) {
    if (role == UserRole.STUDENT) return
    val bgColor: Color
    val textColor: Color
    val label: String
    if (role == UserRole.ADMIN) {
        bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        textColor = MaterialTheme.colorScheme.primary
        label = "ADMIN"
    } else {
        bgColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
        textColor = MaterialTheme.colorScheme.tertiary
        label = "MOD"
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            letterSpacing = 0.5.sp
        )
    }
}

fun formatRelativeLastSeen(lastSeenMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (lastSeenMs == null || lastSeenMs <= 0L) return "Offline"
    val diffSec = ((nowMs - lastSeenMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Last seen just now"
        diffSec < 3600L -> "Last seen ${diffSec / 60L}m ago"
        diffSec < 86_400L -> "Last seen ${diffSec / 3600L}h ago"
        else -> "Last seen ${diffSec / 86_400L}d ago"
    }
}

fun formatPresenceSubtitle(resolved: ResolvedPresence): String {
    if (resolved.isHidden) return "Status hidden"
    val base = when (resolved.state) {
        PresenceState.ONLINE -> "Online"
        PresenceState.INACTIVE -> "Inactive"
        PresenceState.AWAY -> "Away"
        PresenceState.OFFLINE -> formatRelativeLastSeen(resolved.lastSeenAtMs)
    }
    val avail = when (resolved.availability) {
        UserAvailability.STUDYING -> " • 📚 Studying"
        UserAvailability.BUSY -> " • 🔕 Busy"
        UserAvailability.AVAILABLE -> ""
    }
    return "$base$avail"
}

@Composable
fun PresencePill(resolved: ResolvedPresence, modifier: Modifier = Modifier) {
    val palette = LocalCampusPalette.current
    val color = when {
        resolved.isHidden -> palette.offlineGray
        resolved.state == PresenceState.ONLINE -> palette.onlineGreen
        resolved.state == PresenceState.INACTIVE -> palette.inactiveAmber
        resolved.state == PresenceState.AWAY -> palette.awaySlate
        else -> palette.offlineGray
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = formatPresenceSubtitle(resolved),
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}
