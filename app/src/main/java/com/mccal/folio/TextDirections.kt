package com.mccal.folio

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection

/*
 * Right-to-left without right-to-left strings. Folio has no Arabic or Hebrew translation, so under those languages its
 * text stays English while the layout mirrors. Compose lays out text in the layout's direction unless told otherwise,
 * which put an English sentence's period at its start (".There isn't room there") and an ellipsis before its word
 * ("…Rename"). Each text instead takes its direction from its own content, and its default alignment stays on the
 * layout's start edge (the right, in right-to-left), so only the order inside an English line changes. An Arabic app
 * name still reads right to left.
 */

/** [style] with its direction taken from its content, aligned to the layout's start edge unless it says otherwise. */
internal fun TextStyle.followingContent(layoutDirection: LayoutDirection): TextStyle = copy(
    textDirection = TextDirection.Content,
    textAlign = if (textAlign != TextAlign.Unspecified) textAlign
        else if (layoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
)

/** Every style of [this] with [followingContent], for the theme to set once. */
internal fun Typography.followingContent(layoutDirection: LayoutDirection): Typography {
    fun TextStyle.f() = followingContent(layoutDirection)
    return Typography(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}

/** Left-to-right mark: keeps a run of numbers and separators in reading order inside right-to-left text. */
private const val LRM = "‎"

/**
 * A pair of numbers ("1 / 20", "4 × 1") that keeps its order in every layout direction: a right-to-left layout
 * otherwise shows the page indicator as "20 / 1". The marks are invisible and take no width.
 */
internal fun numberPair(first: Int, second: Int, separator: String): String = "$LRM$first$separator$second$LRM"

/** "current / total", as the page indicator shows it. */
internal fun pageOfPages(current: Int, total: Int): String = numberPair(current, total, " / ") // english-only: a separator, not words

/** "width × height", as a widget's size shows it. */
internal fun spanSize(width: Int, height: Int): String = numberPair(width, height, " × ") // english-only: a separator, not words
