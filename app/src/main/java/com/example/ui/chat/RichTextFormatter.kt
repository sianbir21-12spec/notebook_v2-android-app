package com.example.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import com.example.ui.theme.CampusPalette
import com.example.ui.theme.JetBrainsMonoFontFamily

private val TOKEN_REGEX = Regex(
    """(`[^`\n]+`|\*\*[^*\n]+\*\*|\*[^*\n]+\*|_[^_\n]+_|~~[^~\n]+~~|~[^~\n]+~|https?://[^\s<>"']+|@[a-zA-Z0-9_.\-]+)"""
)

fun formatChatMessageText(
    raw: String,
    currentUserName: String,
    primaryColor: Color,
    palette: CampusPalette
): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        for (match in TOKEN_REGEX.findAll(raw)) {
            if (match.range.first > cursor) {
                append(raw.substring(cursor, match.range.first))
            }
            val token = match.value
            when {
                token.startsWith("`") && token.endsWith("`") && token.length >= 2 -> {
                    withStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            background = palette.codeBackground,
                            color = palette.codeText
                        )
                    ) {
                        append(" ${token.substring(1, token.length - 1)} ")
                    }
                }

                token.startsWith("**") && token.endsWith("**") && token.length >= 4 -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(token.substring(2, token.length - 2))
                    }
                }

                token.startsWith("*") && token.endsWith("*") && token.length >= 2 -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(token.substring(1, token.length - 1))
                    }
                }

                token.startsWith("_") && token.endsWith("_") && token.length >= 2 -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(token.substring(1, token.length - 1))
                    }
                }

                token.startsWith("~~") && token.endsWith("~~") && token.length >= 4 -> {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(token.substring(2, token.length - 2))
                    }
                }

                token.startsWith("~") && token.endsWith("~") && token.length >= 2 -> {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(token.substring(1, token.length - 1))
                    }
                }

                token.startsWith("http://") || token.startsWith("https://") -> {
                    withLink(
                        LinkAnnotation.Url(
                            url = token,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = primaryColor,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                        )
                    ) {
                        append(token)
                    }
                }

                token.startsWith("@") -> {
                    val handle = token.removePrefix("@").lowercase()
                    val isMe = currentUserName.isNotBlank() &&
                        currentUserName.lowercase().replace(" ", "") == handle
                    withStyle(
                        SpanStyle(
                            background = if (isMe) palette.mentionBackground else Color.Transparent,
                            color = if (isMe) palette.mentionText else primaryColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    ) {
                        append(token)
                    }
                }

                else -> append(token)
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            append(raw.substring(cursor))
        }
    }
}
