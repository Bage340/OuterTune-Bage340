package com.dd3boh.outertune.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset

internal fun usesPhoneLandscapePlayer(landscape: Boolean, tabletMode: Boolean, wideEnough: Boolean): Boolean =
    landscape && !tabletMode && wideEnough

/** Match BottomSheet's body composition boundary, including the first animated frame. */
internal fun useExpandedPlayerNotice(
    landscapePlayer: Boolean,
    hasSheetPlayer: Boolean,
    playerBodyShown: Boolean,
): Boolean = landscapePlayer && hasSheetPlayer && playerBodyShown

internal enum class ExpandedNoticeOutlet { MEDIA, QUEUE }

internal fun expandedNoticeOutlet(queueSheetEnabled: Boolean, queueBodyShown: Boolean): ExpandedNoticeOutlet =
    if (queueSheetEnabled && queueBodyShown) ExpandedNoticeOutlet.QUEUE else ExpandedNoticeOutlet.MEDIA

internal fun reserveNoticeHeight(constraints: Constraints, measuredHeight: Int): Constraints {
    require(measuredHeight >= 0)
    val reservation = if (constraints.hasBoundedHeight) measuredHeight.coerceAtMost(constraints.maxHeight) else measuredHeight
    return constraints.offset(vertical = -reservation)
}

/**
 * The notice has normal measured height and never shares the content's touch area.
 * An empty host is zero height, so placement does not change idle player geometry.
 * placeRelative keeps this usable in both directions without changing the existing row order.
 */
@Composable
internal fun NoticeReservedPane(
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Box(propagateMinConstraints = true, content = content)
            if (notice != null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { notice() }
            }
        },
    ) { children, constraints ->
        val banner = children.getOrNull(1)?.measure(constraints.copy(minHeight = 0))
        val bannerHeight = banner?.height ?: 0
        val body = children[0].measure(reserveNoticeHeight(constraints, bannerHeight))
        val width = constraints.constrainWidth(maxOf(body.width, banner?.width ?: 0))
        val height = constraints.constrainHeight(body.height + bannerHeight)
        layout(width, height) {
            body.placeRelative(0, 0)
            banner?.placeRelative(0, height - bannerHeight)
        }
    }
}
