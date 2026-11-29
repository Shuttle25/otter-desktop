package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource
import java.util.Locale

/** «55.75580, 37.61730» (+ «· ±12 м»): the phone's coordinatesText. */
fun coordinates(loc: LocationUi): String = "%.5f, %.5f".format(Locale.ROOT, loc.lat, loc.lon)

/** «43 мин», «2 ч», «7 ч 59 мин». */
@Composable
fun durationText(min: Int): String = when {
    min < 60 -> stringResource(Res.string.loc_minutes, min)
    min % 60 == 0 -> stringResource(Res.string.loc_hours, min / 60)
    else -> stringResource(Res.string.loc_hours_minutes, min / 60, min % 60)
}

/** «Обновлено N мин назад · осталось M мин», «Нет обновлений с HH:mm» or «Трансляция завершена». */
@Composable
fun liveLineText(l: LiveUi): String = when {
    l.ended -> stringResource(Res.string.loc_live_ended)
    l.staleSince != null -> stringResource(Res.string.loc_no_updates, l.staleSince)
    else -> {
        val updated = if (l.updatedAgoMin < 1) stringResource(Res.string.loc_live_updated_now)
            else stringResource(Res.string.loc_live_updated, durationText(l.updatedAgoMin))
        if (l.leftMin == null) updated else updated + " · " + stringResource(Res.string.loc_live_left, durationText(l.leftMin))
    }
}

/**
 * A location message (D140/D144) as a card: pin, «Место» or «Трансляция местоположения», the coordinates with their
 * accuracy, and a live share's line. No map picture: the nodes serve vector tiles (tiles.get, MapLibre on the phone)
 * and the desktop has no vector renderer yet.
 */
@Composable
fun LocationCard(localId: Long, loc: LocationUi?, onContainer: Color, metaColor: Color) {
    val live = loc?.live
    Row(Modifier.widthIn(min = 220.dp).padding(start = Dimens.s12, end = Dimens.s12, top = Dimens.s8).testTag("location_$localId"),
        horizontalArrangement = Arrangement.spacedBy(Dimens.s12), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Dimens.s12)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.LocationOn, contentDescription = null,
                tint = if (live != null && !live.ended) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
        Column {
            Text(stringResource(if (live != null) Res.string.loc_live_title else Res.string.loc_title),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = onContainer)
            if (loc != null && loc.known) {
                val acc = if (loc.accuracyM > 0) " · " + stringResource(Res.string.loc_accuracy, loc.accuracyM) else ""
                Text(coordinates(loc) + acc, style = MaterialTheme.typography.bodySmall, color = metaColor)
            }
            if (live != null) Text(liveLineText(live), style = MaterialTheme.typography.bodySmall, color = metaColor,
                modifier = Modifier.testTag("location_live_$localId"))
        }
    }
}
