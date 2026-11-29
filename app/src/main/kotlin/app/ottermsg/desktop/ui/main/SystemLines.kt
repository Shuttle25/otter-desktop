package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.calls.CallOutcome
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.proto.v1.GroupEvent
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Decodes a stored group system event (messages.system_data); null if malformed. */
fun parseGroupEvent(bytes: ByteArray?): GroupEvent? = bytes?.let { runCatching { GroupEvent.parseFrom(it) }.getOrNull() }

/**
 * The phone's group event text (core:ui GroupEventText): rendered from data, never stored. Names are not declined and
 * verbs use the «(а)» form (Otter does not know the actor's gender).
 */
@Composable
fun groupEventText(e: GroupEvent, me: ByteArray, nameOf: (ByteArray) -> String): String {
    val actorIsMe = e.actor.toByteArray().contentEquals(me)
    val actor = nameOf(e.actor.toByteArray())
    val targetsAreMe = e.targetsCount == 1 && e.getTargets(0).toByteArray().contentEquals(me)
    val you = stringResource(Res.string.ev_you)
    val targets = e.targetsList.joinToString(", ") { t -> if (t.toByteArray().contentEquals(me)) you else nameOf(t.toByteArray()) }
    return when (e.type) {
        GroupEvent.Type.CREATED -> if (actorIsMe) stringResource(Res.string.ev_created_me, e.name) else stringResource(Res.string.ev_created, actor, e.name)
        GroupEvent.Type.ADDED -> when {
            targetsAreMe -> stringResource(Res.string.ev_added_you, actor)
            actorIsMe -> stringResource(Res.string.ev_added_me, targets)
            else -> stringResource(Res.string.ev_added, actor, targets)
        }
        GroupEvent.Type.REMOVED -> if (actorIsMe) stringResource(Res.string.ev_removed_me, targets) else stringResource(Res.string.ev_removed, actor, targets)
        GroupEvent.Type.YOU_WERE_REMOVED -> stringResource(Res.string.ev_you_removed, actor)
        GroupEvent.Type.LEFT -> if (actorIsMe) stringResource(Res.string.ev_left_me) else stringResource(Res.string.ev_left, actor)
        GroupEvent.Type.RENAMED -> if (actorIsMe) stringResource(Res.string.ev_renamed_me, e.name) else stringResource(Res.string.ev_renamed, actor, e.name)
        GroupEvent.Type.ADMIN_GRANTED -> when {
            targetsAreMe -> stringResource(Res.string.ev_admin_you, actor)
            actorIsMe -> stringResource(Res.string.ev_admin_me, targets)
            else -> stringResource(Res.string.ev_admin, actor, targets)
        }
        GroupEvent.Type.ADMIN_REVOKED -> if (actorIsMe) stringResource(Res.string.ev_unadmin_me, targets) else stringResource(Res.string.ev_unadmin, actor, targets)
        GroupEvent.Type.UNDECRYPTABLE -> stringResource(Res.string.ev_undecryptable, actor)
        else -> stringResource(Res.string.ev_unknown)
    }
}

/** Calls ring only on the phone: an incoming or missed call line tells the user where to answer. */
fun answersOnPhone(outcome: Int): Boolean = outcome == CallOutcome.INCOMING.code || outcome == CallOutcome.MISSED.code

/**
 * A call line's text (D80; core:ui CallLineText), except that the desktop can't take calls: incoming and missed
 * calls read «Звонок — ответьте на телефоне».
 */
@Composable
fun callLineText(outcome: Int, durationS: Long): String {
    val d = "%d:%02d".format(durationS / 60, durationS % 60)
    return when {
        answersOnPhone(outcome) -> stringResource(Res.string.call_line_on_phone)
        outcome == CallOutcome.OUTGOING.code -> stringResource(Res.string.call_line_outgoing, d)
        outcome == CallOutcome.DECLINED.code -> stringResource(Res.string.call_line_declined)
        outcome == CallOutcome.NO_ANSWER.code -> stringResource(Res.string.call_line_no_answer)
        outcome == CallOutcome.BUSY.code -> stringResource(Res.string.call_line_busy)
        else -> stringResource(Res.string.call_line_failed)
    }
}

fun deliveryStatusLabel(status: Int): StringResource = when (status) {
    MessageStatus.PENDING -> Res.string.status_pending
    MessageStatus.SENT -> Res.string.status_sent
    MessageStatus.DELIVERED -> Res.string.status_delivered
    MessageStatus.READ -> Res.string.status_read
    else -> Res.string.status_failed
}

/** Centred system line (group events, resets, key changes, removed members) on surfaceVariant. */
@Composable
fun SystemLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Dimens.s16, vertical = Dimens.s8), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(max = 480.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = Dimens.s12, vertical = Dimens.s4))
        }
    }
}

/** A call line, aligned like a bubble of the calling side; not clickable on the desktop (no calls here). */
@Composable
fun CallLine(text: String, outgoing: Boolean, missed: Boolean) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Dimens.s16, vertical = Dimens.s4),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(max = 480.dp)) {
            Row(Modifier.padding(horizontal = Dimens.s12, vertical = Dimens.s8), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                val color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                Icon(Icons.Outlined.Call, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
            }
        }
    }
}

/** Day separator: «Сегодня», «Вчера», «3 марта», «3 марта 2025». */
@Composable
fun DateSeparator(date: LocalDate, today: LocalDate = LocalDate.now()) {
    val text = when (date) {
        today -> stringResource(Res.string.conv_today)
        today.minusDays(1) -> stringResource(Res.string.conv_yesterday)
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.getDefault()))
    }
    Box(Modifier.fillMaxWidth().padding(vertical = Dimens.s12), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimens.s12, vertical = Dimens.s4).semantics { heading() })
        }
    }
}
