package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.avatar.AvatarRules

/** D162: what happened to a new profile photo («Фото обновлено» / «Не удалось сохранить фото»). */
enum class PhotoResult { Saved, Failed }

/**
 * D162: my photo as a JPEG at [AvatarRules.EDGE] px: [prepare] (quality → JPEG) is tried at each of
 * [AvatarRules.QUALITIES] until the result passes [AvatarRules.valid]; null if none does or the photo can't be read.
 */
fun makeAvatar(prepare: (quality: Int) -> ByteArray): ByteArray? = try {
    AvatarRules.QUALITIES.split(',').map { it.trim().toInt() }.firstNotNullOfOrNull { q -> prepare(q).takeIf(AvatarRules::valid) }
} catch (_: Exception) { null } // PhotoPrep.Unreadable, I/O
