package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.util.PatternsCompat

private val SAFE_WEB_SCHEMES = setOf("http", "https")
private val TRAILING_PUNCTUATION = setOf('.', ',', '!', '?', ';', ':', '\'', '"', ']')
private val LEADING_WRAPPERS = setOf('(', '[', '{', '<', '"', '\'')
private val EXPLICIT_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

private data class DetectedLink(
    val start: Int,
    val end: Int,
    val uri: String,
)

@Composable
fun LinkifiedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val context = LocalContext.current
    val linkInteractionListener = remember(context) {
        LinkInteractionListener { annotation ->
            if (annotation is LinkAnnotation.Url) {
                openSafeLink(context, annotation.url)
            }
        }
    }
    val annotatedText = remember(text, linkColor, linkInteractionListener) {
        buildLinkifiedAnnotatedString(
            text = text,
            linkColor = linkColor,
            linkInteractionListener = linkInteractionListener,
        )
    }

    Text(
        text = annotatedText,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
    )
}

private fun buildLinkifiedAnnotatedString(
    text: String,
    linkColor: Color,
    linkInteractionListener: LinkInteractionListener,
): AnnotatedString {
    val links = findSafeLinks(text)
    if (links.isEmpty()) return AnnotatedString(text)

    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        ),
    )

    return buildAnnotatedString {
        append(text)
        links.forEach { link ->
            addLink(
                url = LinkAnnotation.Url(
                    url = link.uri,
                    styles = linkStyles,
                    linkInteractionListener = linkInteractionListener,
                ),
                start = link.start,
                end = link.end,
            )
        }
    }
}

private fun findSafeLinks(text: String): List<DetectedLink> {
    if (text.isBlank()) return emptyList()

    val detected = mutableListOf<DetectedLink>()

    // 1. Match email addresses first so their domain parts aren't double-linked as web URLs.
    val emailMatcher = PatternsCompat.EMAIL_ADDRESS.matcher(text)
    while (emailMatcher.find()) {
        val start = emailMatcher.start()
        val end = emailMatcher.end()
        if (hasUnsafeSchemePrefix(text, start, allowedSchemes = setOf("mailto"))) continue

        val raw = text.substring(start, end)
        val normalized = normalizeSafeMailto(raw) ?: continue
        detected.add(DetectedLink(start = start, end = end, uri = normalized))
    }

    // 2. Match web URLs and reject overlaps or unsafe schemes.
    val urlMatcher = PatternsCompat.WEB_URL.matcher(text)
    while (urlMatcher.find()) {
        val rawStart = urlMatcher.start()
        val rawEnd = trimTrailingPunctuation(text, rawStart, urlMatcher.end())
        if (rawEnd <= rawStart) continue
        if (detected.any { rawStart < it.end && rawEnd > it.start }) continue
        if (rawStart > 0 && text[rawStart - 1] == '@') continue
        if (hasUnsafeSchemePrefix(text, rawStart, allowedSchemes = SAFE_WEB_SCHEMES)) continue

        val raw = text.substring(rawStart, rawEnd)
        val normalized = normalizeSafeWebUrl(raw) ?: continue
        detected.add(DetectedLink(start = rawStart, end = rawEnd, uri = normalized))
    }

    return detected.sortedBy { it.start }
}

private fun trimTrailingPunctuation(text: String, start: Int, end: Int): Int {
    var trimmedEnd = end
    while (trimmedEnd > start) {
        val ch = text[trimmedEnd - 1]
        if (ch in TRAILING_PUNCTUATION) {
            trimmedEnd--
            continue
        }
        if (ch == ')') {
            val candidate = text.substring(start, trimmedEnd)
            val openCount = candidate.count { it == '(' }
            val closeCount = candidate.count { it == ')' }
            if (closeCount > openCount) {
                trimmedEnd--
                continue
            }
        }
        break
    }
    return trimmedEnd
}

private fun hasUnsafeSchemePrefix(
    text: String,
    matchStart: Int,
    allowedSchemes: Set<String>,
): Boolean {
    if (matchStart <= 0) return false
    var tokenStart = matchStart
    while (tokenStart > 0 && !text[tokenStart - 1].isWhitespace()) {
        tokenStart--
    }
    while (tokenStart < matchStart && text[tokenStart] in LEADING_WRAPPERS) {
        tokenStart++
    }
    if (tokenStart >= matchStart) return false

    val prefix = text.substring(tokenStart, matchStart)
    val schemeMatch = EXPLICIT_SCHEME_REGEX.find(prefix) ?: return false
    val scheme = schemeMatch.value.removeSuffix(":").lowercase()
    return scheme !in allowedSchemes
}

private fun normalizeSafeWebUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    val hasExplicitScheme = EXPLICIT_SCHEME_REGEX.containsMatchIn(trimmed)
    val candidate = if (hasExplicitScheme) {
        val scheme = trimmed.substringBefore(':').lowercase()
        if (scheme !in SAFE_WEB_SCHEMES) return null
        trimmed
    } else {
        "https://$trimmed"
    }

    return validateSafeUri(candidate)?.toString()
}

private fun normalizeSafeMailto(raw: String): String? {
    val trimmed = raw.trim()
    if (!PatternsCompat.EMAIL_ADDRESS.matcher(trimmed).matches()) return null
    return "mailto:$trimmed"
}

private fun validateSafeUri(rawUri: String): Uri? {
    val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    return when {
        scheme in SAFE_WEB_SCHEMES -> {
            val host = uri.host
            if (host.isNullOrBlank() || host.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
                null
            } else {
                uri
            }
        }
        scheme == "mailto" -> {
            val address = uri.schemeSpecificPart?.trim().orEmpty()
            if (address.isNotEmpty() && PatternsCompat.EMAIL_ADDRESS.matcher(address).matches()) {
                uri
            } else {
                null
            }
        }
        else -> null
    }
}

private fun openSafeLink(context: Context, rawUri: String) {
    val uri = validateSafeUri(rawUri)
    if (uri == null) {
        Toast.makeText(context, "Unsupported link", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = if (uri.scheme.equals("mailto", ignoreCase = true)) {
        Intent(Intent.ACTION_SENDTO, uri)
    } else {
        Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
    }.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app available to open this link", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(context, "Couldn't open link", Toast.LENGTH_SHORT).show()
    }
}
