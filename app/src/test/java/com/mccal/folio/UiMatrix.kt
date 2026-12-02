package com.mccal.folio

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.robolectric.RuntimeEnvironment

/**
 * The UI matrix (testing.md, TST-12 to TST-14): one composable rendered under each [UiConfig] (window, text size, locale and
 * direction), with real text measurement (`@GraphicsMode(NATIVE)` on the test class), a PNG per configuration when
 * `-Pfolio.captureUi` is set, and the layout checks in [uiDefects]. Compose's `enableAccessibilityChecks()` (Compose 1.8.3) is
 * not used: under Robolectric 4.17 it passed a 20 dp unlabeled button, so it checked nothing (testing.md, Gaps).
 *
 * The windows are the Mockup Lab's Galaxy Z Fold8 sizes (app/src/test/resources/screen-matrix.json). The locales are Android's
 * pseudolocales, which exist because the debug build turns them on: en-XA is accented and about 30% longer, ar-XB is
 * right-to-left. A test class is a `ParameterizedRobolectricTestRunner` over [UiMatrix.configs]; see UiMatrixScreensTest.
 */
data class UiConfig(val name: String, val widthDp: Int, val heightDp: Int, val fontScale: Float, val locale: String?, val rtl: Boolean = false) {
    /** Robolectric qualifiers, in Android's order: locale, direction, then width and height. */
    val qualifiers: String get() = listOfNotNull(locale, if (rtl) "ldrtl" else null, "w${widthDp}dp", "h${heightDp}dp").joinToString("-")
    override fun toString() = name
}

internal object UiMatrix {
    private val windows = listOf("cover" to (475 to 751), "inner" to (932 to 704))
    private val scales = listOf("100" to 1f, "200" to 2f)
    private val locales = listOf(Triple("en", null, false), Triple("xa", "en-rXA", false), Triple("xb", "ar-rXB", true))

    /** Every window x text size x locale: 12 configurations, named like `cover-200-xb`. */
    val configs: List<UiConfig> = windows.flatMap { (window, size) ->
        scales.flatMap { (scale, fontScale) ->
            locales.map { (locale, qualifier, rtl) -> UiConfig("$window-$scale-$locale", size.first, size.second, fontScale, qualifier, rtl) }
        }
    }

    /** Where `-Pfolio.captureUi` writes the PNGs (relative to app/, the unit tests' working directory); CI uploads this folder. */
    const val OUTPUT_DIR = "build/outputs/roborazzi/ui-matrix"
}

/** The kinds of layout defect [uiDefects] finds without a golden image. */
internal enum class UiDefectKind {
    /** A text ends in "…" or draws past its own box (its letters are clipped). */
    TEXT_CUT,
    /** A line ends between two letters of one word ("Suggestion" / "s"). */
    MID_WORD_BREAK,
    /** Something you can tap is under 48 x 48 dp (A11Y-1). */
    SMALL_TARGET,
    /** Text or something you can tap reaches outside the window, outside anything that scrolls. */
    OUT_OF_WINDOW,
}

internal data class UiDefect(val kind: UiDefectKind, val detail: String)

/**
 * A defect that is on main today, written down so the matrix passes while the fix is on its way. The count is exact: one
 * more defect of the kind fails the test (a new problem), and so does one fewer (the entry is stale and must be updated).
 */
internal data class KnownUiGap(val screen: String, val config: String, val kind: UiDefectKind, val count: Int, val reason: String, val fixedBy: String)

/** The outer rule sets the configuration before the compose rule starts its activity. */
internal fun uiMatrixRules(config: UiConfig, compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>): TestRule =
    RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers(config.qualifiers)
            RuntimeEnvironment.setFontScale(config.fontScale)
        }
    }).around(compose)

internal fun uiMatrixComposeRule() = createAndroidComposeRule<ComponentActivity>()

/**
 * Renders [content], saves the PNG (when capturing) and returns the layout defects found.
 * Popups and dialogs are their own windows, so every root is walked.
 */
internal fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>.renderUiMatrix(
    screen: String, config: UiConfig, content: @Composable () -> Unit,
): List<UiDefect> {
    setContent(content)
    waitForIdle()
    captureScreenRoboImage("${UiMatrix.OUTPUT_DIR}/${screen}_${config.name}.png")
    val rootNodes = onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = true)
    val density = activity.resources.displayMetrics.density
    val window = activity.resources.configuration.let { it.screenWidthDp * density to it.screenHeightDp * density }
    return rootNodes.flatMap { uiDefects(it, density, window) }
}

/** The layout checks, over one window's semantics tree (unmerged, so every Text and every clickable is seen). */
internal fun uiDefects(root: SemanticsNode, density: Float, window: Pair<Float, Float>): List<UiDefect> {
    val defects = mutableListOf<UiDefect>()
    fun visit(node: SemanticsNode, insideScroll: Boolean) {
        val config = node.config
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
        val label = text ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: config.getOrNull(SemanticsProperties.TestTag) ?: "node ${node.id}"
        val widthDp = node.size.width / density
        val heightDp = node.size.height / density
        val visible = node.size.width > 0 && node.size.height > 0
        if (visible && text != null) {
            val layouts = mutableListOf<TextLayoutResult>()
            config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            layouts.forEach { layout ->
                val whole = layout.layoutInput.text.text
                // Not hasVisualOverflow: with letter spacing it is true for a fraction of a pixel on text that fits ("SPOTLIGHT"),
                // so the text has to need more than a pixel beyond its box.
                // The paragraph is as wide as the space offered, so the widest line is what has to fit.
                val overWidth = ((0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) - layout.getLineLeft(it) } ?: 0f) - layout.size.width
                val overHeight = layout.multiParagraph.height - layout.size.height
                val ellipsized = (0 until layout.lineCount).any { layout.isLineEllipsized(it) } || layout.multiParagraph.didExceedMaxLines
                if (ellipsized || overWidth > 1f || overHeight > 1f) {
                    val how = if (ellipsized) "ends in an ellipsis" else "needs ${"%.1f".format(overWidth / density)} x ${"%.1f".format(overHeight / density)} dp more"
                    defects += UiDefect(UiDefectKind.TEXT_CUT, "\"$whole\" $how (${layout.lineCount} lines, ${"%.0f".format(widthDp)} dp wide)")
                }
                for (line in 0 until layout.lineCount - 1) {
                    val end = layout.getLineEnd(line)
                    if (end in 1 until whole.length && whole[end - 1].isLetterOrDigit() && whole[end].isLetterOrDigit()) {
                        defects += UiDefect(UiDefectKind.MID_WORD_BREAK, "\"$whole\" breaks inside a word: \"${whole.substring(0, end)}\" / \"${whole.substring(end)}\"")
                    }
                }
            }
        }
        val clickable = config.getOrNull(SemanticsActions.OnClick) != null
        // The node's laid-out size: minimumInteractiveComponentSize grows it to 48 dp. Not touchBoundsInRoot, which is clipped to
        // what is on screen, so a switch scrolled out of view reads as 0 x 0.
        if (visible && clickable && (widthDp < 47.5f || heightDp < 47.5f)) {
            defects += UiDefect(UiDefectKind.SMALL_TARGET, "\"$label\" is ${"%.0f".format(widthDp)} x ${"%.0f".format(heightDp)} dp")
        }
        if (visible && !insideScroll && (clickable || text != null)) {
            val position = node.positionOnScreen
            val outside = position.x < -0.5f || position.y < -0.5f ||
                position.x + node.size.width > window.first + 0.5f || position.y + node.size.height > window.second + 0.5f
            if (outside) defects += UiDefect(UiDefectKind.OUT_OF_WINDOW, "\"$label\" at ${"%.0f".format(position.x / density)}, ${"%.0f".format(position.y / density)} dp, " +
                "${"%.0f".format(widthDp)} x ${"%.0f".format(heightDp)} dp, window ${"%.0f".format(window.first / density)} x ${"%.0f".format(window.second / density)} dp")
        }
        val scrolls = insideScroll || config.getOrNull(SemanticsActions.ScrollBy) != null
        node.children.forEach { visit(it, scrolls) }
    }
    visit(root, false)
    return defects
}

/**
 * Compares what was found with the known gaps for this screen and configuration, kind by kind, and fails with every
 * difference: a new defect, or a known gap that has gone (update or remove its entry).
 */
internal fun assertOnlyKnownUiGaps(screen: String, config: UiConfig, found: List<UiDefect>, gaps: List<KnownUiGap>) {
    val problems = UiDefectKind.entries.mapNotNull { kind ->
        val these = found.filter { it.kind == kind }
        val gap = gaps.singleOrNull { it.screen == screen && it.config == config.name && it.kind == kind }
        val allowed = gap?.count ?: 0
        when {
            these.size > allowed -> "$kind: ${these.size} found, $allowed known" + these.joinToString("") { "\n    - ${it.detail}" }
            these.size < allowed -> "$kind: $allowed known (${gap?.fixedBy}) but ${these.size} found; the fix has landed, so update or remove the KnownUiGap" +
                these.joinToString("") { "\n    - ${it.detail}" }
            else -> null
        }
    }
    if (problems.isNotEmpty()) throw AssertionError("$screen at ${config.name} (${config.qualifiers}, font ${config.fontScale}):\n  " + problems.joinToString("\n  "))
}
