package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.Composable
import app.ottermsg.core.data.media.FileReaders
import app.ottermsg.core.data.news.NewsText
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.entity.PinEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.proto.v1.Announcement
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.proto.v1.PinMessage
import org.jetbrains.compose.resources.stringResource
import java.util.Locale

/** One line of a pinned message (D161), turned into text at display time (strings, the app's language for news). */
sealed interface PinSnippet {
    data class Text(val text: String) : PinSnippet
    data class Photo(val caption: String) : PinSnippet
    data class File(val name: String) : PinSnippet
    data object Location : PinSnippet
    /** A news item: Russian/English picked at display time (D69). */
    data class News(val ru: String, val en: String) : PinSnippet
    /** The target message is not stored here (deleted, never came). */
    data object Gone : PinSnippet
}

/** A visible pin of the chat joined with its message: the strip and the «Закреплённые сообщения» list (D161). */
data class PinUi(
    val localId: Long, val snippet: PinSnippet,
    /** The pinned message's sender ("" for my own: [outgoing]). */
    val senderName: String, val outgoing: Boolean, val sentMs: Long,
    /** Pinned for everyone: unpinning asks «Открепить у всех» / «Только у меня». */
    val shared: Boolean,
)

/**
 * Pure (D161): unpinning [localId] asks «Открепить у всех» / «Только у меня» only for a shared pin in a chat where pins
 * can be shared ([canShare]); otherwise it is unpinned on this device at once. The message menu and the pinned list agree.
 */
fun unpinAsks(pins: List<PinUi>, canShare: Boolean, localId: Long): Boolean = canShare && pins.any { it.localId == localId && it.shared }

/** A SYSTEM_PIN line (D161): «Анна закрепила «…»»; [actor] null = me («Вы закрепили…»). */
data class PinLineUi(val actor: String?, val pinned: Boolean, val snippet: PinSnippet)

/** Pure (D161): what a stored message looks like in a pin snippet. */
fun pinSnippet(m: MessageEntity?): PinSnippet = when (m?.kind) {
    null -> PinSnippet.Gone
    MessageKind.PHOTO -> PinSnippet.Photo(m.body)
    MessageKind.FILE -> PinSnippet.File(FileReaders.share(m)?.name ?: "")
    MessageKind.LOCATION -> PinSnippet.Location
    MessageKind.NEWS -> m.systemData?.let { runCatching { Announcement.parseFrom(it) }.getOrNull() }
        ?.let { PinSnippet.News(it.textRu, it.textEn) } ?: PinSnippet.Text(m.body)
    else -> PinSnippet.Text(m.body)
}

/**
 * Pure (D161): the visible pins (newest first, as stored) joined with the chat's messages by message id. A pin whose
 * message is not stored here is left out (nothing to jump to or to unpin by id).
 */
fun pinUis(pins: List<PinEntity>, msgs: List<MessageEntity>, names: Map<String, String>, isGroup: Boolean, title: String): List<PinUi> {
    if (pins.isEmpty()) return emptyList()
    val byId = msgs.associateBy { it.messageId.hex() }
    return pins.mapNotNull { p ->
        val m = byId[p.messageId.hex()] ?: return@mapNotNull null
        val sender = when { m.outgoing -> ""; isGroup -> names[m.senderId.hex()] ?: "?"; else -> title }
        PinUi(m.localId, pinSnippet(m), sender, m.outgoing, m.sentMs, p.shared)
    }
}

/** Pure (D161): a SYSTEM_PIN message ([MessageEntity.systemData] = PinMessage) with its target looked up in [byId]. */
fun pinLine(m: MessageEntity, byId: Map<String, MessageEntity>, actorName: String): PinLineUi? {
    val p = m.systemData?.let { runCatching { PinMessage.parseFrom(it) }.getOrNull() } ?: return null
    val target = byId[p.messageId.toByteArray().hex()]
    return PinLineUi(if (m.outgoing) null else actorName, p.pinned, pinSnippet(target))
}

/** First [max] characters + «…» when longer; never splits a surrogate pair. */
fun clipSnippet(text: String, max: Int): String {
    if (text.length <= max) return text
    var end = max
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
    return text.substring(0, end).trimEnd() + "…"
}

/**
 * A pin snippet as one line of text (D161), clipped to [max]: «📷 Фото · caption», «📎 name», «📍 Местоположение», news in
 * the app's language (the JVM locale «Язык» sets, as the conversation picks it).
 */
@Composable
fun pinSnippetText(s: PinSnippet, max: Int = Int.MAX_VALUE): String {
    val photo = stringResource(Res.string.pin_snippet_photo)
    val text = when (s) {
        is PinSnippet.Text -> s.text
        is PinSnippet.Photo -> if (s.caption.isBlank()) photo else "$photo · ${s.caption}"
        is PinSnippet.File -> "📎 ${s.name}"
        PinSnippet.Location -> stringResource(Res.string.pin_snippet_location)
        is PinSnippet.News -> NewsText.pick(s.ru, s.en, Locale.getDefault().language)
        PinSnippet.Gone -> stringResource(Res.string.pin_snippet_gone)
    }
    return clipSnippet(text.replace('\n', ' ').trim(), max)
}

/** The text of a SYSTEM_PIN line (D161): «Вы закрепили «…»» / «Анна открепил(а) «…»», the snippet clipped to [PIN_LINE_SNIPPET]. */
@Composable
fun pinLineText(l: PinLineUi): String {
    val snippet = pinSnippetText(l.snippet, max = PIN_LINE_SNIPPET)
    return when {
        l.actor == null && l.pinned -> stringResource(Res.string.pin_line_you_pinned, snippet)
        l.actor == null -> stringResource(Res.string.pin_line_you_unpinned, snippet)
        l.pinned -> stringResource(Res.string.pin_line_pinned, l.actor, snippet)
        else -> stringResource(Res.string.pin_line_unpinned, l.actor, snippet)
    }
}

/** System lines clip the pinned message's text to this many characters (D161). */
const val PIN_LINE_SNIPPET = 40
