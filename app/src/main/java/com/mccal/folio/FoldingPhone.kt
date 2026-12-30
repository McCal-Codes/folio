package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * A phone that opens like a book, drawn with its hinge at [degrees], and [inside] across its two inside halves. [inside] is laid out once
 * at its own size and drawn twice, half on each side, so moving the hinge only draws again.
 */
@Composable
internal fun FoldingPhone(body: PhoneBody, degrees: () -> Float, modifier: Modifier = Modifier, inside: @Composable () -> Unit) {
    val screen = rememberGraphicsLayer()
    var full by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.StandByBg).testTag("folding-phone")) {
        val tall = standByPreviewHeight(maxWidth, LocalConfiguration.current.screenHeightDp.dp)
        Box(Modifier.height(tall).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // Kept, not shown: the phone below draws it.
            Box(Modifier.wrapContentSize(unbounded = true).drawWithContent {
                screen.record { this@drawWithContent.drawContent() }
                if (full != screen.size) full = screen.size
            }) { inside() }
            Box(Modifier.matchParentSize().drawBehind {
                val view = PhoneView(body, openPose(degrees()), size, size.minDimension * .08f)
                tablePool(view, body.long, Color.White.copy(alpha = .1f))
                for (half in listOf(1, 0)) phoneHalf(view, body, half)
                if (full.width <= 0 || full.height <= 0) return@drawBehind
                for (side in listOf(PhoneScreen.INSIDE_BACK, PhoneScreen.INSIDE_COVER)) if (view.seen(side)) drawIntoCanvas { canvas ->
                    canvas.within(view.onScreen(side)) {
                        canvas.clipPath(phoneScreenShape(body, side))
                        canvas.save()
                        // The hinge stands up, so the picture lies on its side in the screen's own space.
                        canvas.translate(body.long, if (side == PhoneScreen.INSIDE_BACK) -body.half else 0f)
                        canvas.rotate(90f)
                        scale(body.half * 2 / full.width, body.long / full.height, Offset.Zero) { drawLayer(screen) }
                        canvas.restore()
                        canvas.phoneCameras(body, side)
                    }
                }
            })
        }
    }
}
