package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.otter_family_avatar
import app.ottermsg.desktop.res.otter_news_avatar
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.OtterTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** One coloured-initials pair (raw ARGB). */
data class AvatarColors(val background: Long, val text: Long)

/** The phone's AvatarPalette (core:ui): the colour comes from the stable id, so renaming never changes it. */
object AvatarPalette {
    val Light = listOf(
        AvatarColors(0xFFDCF1E3, 0xFF17382D), AvatarColors(0xFFD2EEEA, 0xFF00463E), AvatarColors(0xFFE4EBD5, 0xFF3A4A1E),
        AvatarColors(0xFFF3E7CF, 0xFF5A4100), AvatarColors(0xFFF9E0D2, 0xFF6B2F12), AvatarColors(0xFFF6DDE2, 0xFF6A2335),
        AvatarColors(0xFFE6E0F3, 0xFF3F2F6B), AvatarColors(0xFFD9E8F5, 0xFF1B3F5E),
    )
    val Dark = listOf(
        AvatarColors(0xFF25463A, 0xFFE0F4E7), AvatarColors(0xFF1F4A44, 0xFFCDEFE9), AvatarColors(0xFF39452A, 0xFFE3EDCF),
        AvatarColors(0xFF4A3D1E, 0xFFF5E6C4), AvatarColors(0xFF512F22, 0xFFFADBCB), AvatarColors(0xFF4D2830, 0xFFF8D8DF),
        AvatarColors(0xFF3A3352, 0xFFE5DEF8), AvatarColors(0xFF213B50, 0xFFD5E6F5),
    )
    fun indexFor(seed: ByteArray): Int = if (seed.isEmpty()) 0 else (seed[0].toInt() and 0xFF) % Light.size
    fun colorsFor(seed: ByteArray, dark: Boolean): AvatarColors = (if (dark) Dark else Light)[indexFor(seed)]
}

fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }

private val FamilyCircle = Color(0xFFDCF1E3)

const val AVATAR_PHOTO_TAG = "avatar_photo"
const val AVATAR_INITIALS_TAG = "avatar_initials"
const val AVATAR_ART_TAG = "avatar_art"

/**
 * The phone's OtterAvatar: family art, the news otter, the person's profile photo (D162, [LocalAvatarPhotos] by the
 * user id in [seed]) or coloured initials, sized in dp so they never outgrow the circle (D160). Decorative (the row
 * names the chat).
 */
@Composable
fun Avatar(name: String, seed: ByteArray, size: Dp = Dimens.avatarList, family: Boolean = false, news: Boolean = false,
           modifier: Modifier = Modifier) {
    if (news || family) {
        val art: DrawableResource = if (news) Res.drawable.otter_news_avatar else Res.drawable.otter_family_avatar
        Box(modifier.size(size).clip(CircleShape).background(FamilyCircle).clearAndSetSemantics { testTag = AVATAR_ART_TAG },
            contentAlignment = Alignment.Center) {
            Image(painterResource(art), contentDescription = null, contentScale = if (news) ContentScale.Crop else ContentScale.Fit,
                modifier = if (news) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(size * 0.06f))
        }
        return
    }
    val photo = LocalAvatarPhotos.current.small(seed)
    if (photo != null) {
        Image(photo, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape).clearAndSetSemantics { testTag = AVATAR_PHOTO_TAG })
        return
    }
    val c = AvatarPalette.colorsFor(seed, OtterTheme.extraColors.dark)
    val fontSize = with(LocalDensity.current) { (size * 0.38f).toSp() }
    // the box itself has no semantics; the text's are replaced by the tag (decorative)
    Box(modifier.size(size).background(Color(c.background), CircleShape), contentAlignment = Alignment.Center) {
        Text(initials(name), color = Color(c.text), fontSize = fontSize, lineHeight = TextUnit.Unspecified,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics { testTag = AVATAR_INITIALS_TAG })
    }
}

const val READ_BADGE_TAG = "delivery-read-badge"

/** The phone's ticks (design B): clock / ✓ / ✓✓ in [ink], READ = ✓✓ in a filled teal circle, failure in red. */
@Composable
fun DeliveryStatusIcon(status: Int, ink: Color, modifier: Modifier = Modifier) {
    val label = stringResource(deliveryStatusLabel(status))
    if (status == MessageStatus.READ) {
        Box(modifier.size(16.dp).background(MaterialTheme.colorScheme.primary, CircleShape).testTag(READ_BADGE_TAG)
            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DoneAll, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
        }
        return
    }
    val icon = when (status) {
        MessageStatus.PENDING -> Icons.Outlined.Schedule
        MessageStatus.SENT -> Icons.Outlined.Done
        MessageStatus.DELIVERED -> Icons.Outlined.DoneAll
        else -> Icons.Outlined.ErrorOutline
    }
    Icon(icon, contentDescription = label, tint = if (status == MessageStatus.FAILED) MaterialTheme.colorScheme.error else ink,
        modifier = modifier.size(16.dp))
}

/** Calm one-line status strip (offline / connecting). */
@Composable
fun StatusBanner(text: String, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8).testTag("status_banner"))
    }
}

/** Centred empty state with an optional otter picture. */
@Composable
fun EmptyState(title: String, text: String, art: DrawableResource? = null, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(Dimens.s24), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.s12),
            modifier = Modifier.widthIn(max = 360.dp)) {
            if (art != null) Image(painterResource(art), contentDescription = null, modifier = Modifier.heightIn(max = 160.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}
