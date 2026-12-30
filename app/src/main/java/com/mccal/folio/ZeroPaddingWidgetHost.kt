package com.mccal.folio

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset

internal class ZeroPaddingWidgetHost(context: Context, hostId: Int) : AppWidgetHost(context, hostId) {
    override fun onCreateView(context: Context, appWidgetId: Int,
        appWidget: AppWidgetProviderInfo): AppWidgetHostView =
        ZeroPaddingWidgetHostView(context)

    /** An app that provides widgets was updated or removed: its widgets go blank and come back, or stay "unavailable". */
    override fun onProvidersChanged() {
        super.onProvidersChanged()
        Diagnostics.event("Widget providers changed") // english-only
    }
}

private class ZeroPaddingWidgetHostView(context: Context) : AppWidgetHostView(context) {
    private var providerOwnsVerticalGesture = false
    private val publishCurrentSize = Runnable {
        if (!isAttachedToWindow || appWidgetId < 0 || width <= 0 || height <= 0) return@Runnable
        val density = resources.displayMetrics.density
        publishExactWidgetSize(this, width / density, height / density)
    }

    init {
        addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left > 0 && bottom - top > 0 && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) {
                scheduleSizePublication()
            }
        }
    }

    /**
     * The view Android shows when a widget's content cannot be drawn (the provider's views failed to inflate, or its process was gone): the
     * "can't load widget" a person sees. Noted in the trail with the providing app and the widget's size, so a report says which widget and when.
     */
    override fun getErrorView(): android.view.View {
        Diagnostics.event("Widget ${appWidgetId} (${appWidgetInfo?.provider?.packageName ?: "not bound"}) could not be drawn at " + // english-only
            "${(width / resources.displayMetrics.density).toInt()}×${(height / resources.displayMetrics.density).toInt()} dp")
        return super.getErrorView()
    }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        setPadding(0, 0, 0, 0)
        scheduleSizePublication()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scheduleSizePublication()
    }

    override fun onSizeChanged(widthPx: Int, heightPx: Int, oldWidthPx: Int, oldHeightPx: Int) {
        super.onSizeChanged(widthPx, heightPx, oldWidthPx, oldHeightPx)
        if (appWidgetId < 0 || widthPx <= 0 || heightPx <= 0) return
        // Avoid provider IPC inside a View/Compose layout callback. Coalesce size publication
        // until after the current layout pass finishes.
        scheduleSizePublication()
    }

    override fun onDetachedFromWindow() {
        if (providerOwnsVerticalGesture) parent?.requestDisallowInterceptTouchEvent(false)
        providerOwnsVerticalGesture = false
        removeCallbacks(publishCurrentSize)
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Compose's Home column is vertically scrollable too. Give a provider's
                // ListView/ScrollView the uninterrupted native stream when DOWN hit that
                // content. The common pager observes Initial events before AndroidView, so
                // a horizontal swipe can still claim its axis and cancel this stream.
                providerOwnsVerticalGesture = nativeWidgetConsumesVerticalGesture(
                    this,
                    Offset(event.rawX, event.rawY),
                )
                if (providerOwnsVerticalGesture) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (providerOwnsVerticalGesture) parent?.requestDisallowInterceptTouchEvent(false)
                providerOwnsVerticalGesture = false
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun scheduleSizePublication() {
        removeCallbacks(publishCurrentSize)
        post(publishCurrentSize)
    }
}

internal fun exactWidgetSizeOptions(widthDp: Float, heightDp: Float) = Bundle().apply {
    val width = widthDp.coerceAtLeast(1f)
    val height = heightDp.coerceAtLeast(1f)
    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width.toInt())
    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width.toInt())
    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height.toInt())
    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height.toInt())
    putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(width, height)))
}

/** Samsung's own widgets (Calendar, Weather, Clock) read the layout to draw from this option; other widgets ignore it. */
private const val OPTION_SAMSUNG_WIDGET_SIZE = "semWidgetSize"
private const val SAMSUNG_SIZE_UNSET = 0
private const val SAMSUNG_SIZE_LARGE = 16
private const val SAMSUNG_SIZE_EXTRA_LARGE = 32

/**
 * The layout a Samsung widget should use, or 0 to let it work that out from its size. Left alone it wants 268 dp of width for the full
 * layout in portrait but 345 dp in landscape, so on an unfolded screen a full-width widget between the two dropped to the reduced one
 * (Calendar lost its month, Weather its days). In that range it is told what the same size gets in portrait.
 */
internal fun samsungWidgetSize(widthDp: Float, heightDp: Float, landscape: Boolean): Int = when {
    !landscape || widthDp < 268f || widthDp >= 345f || heightDp < 131f -> SAMSUNG_SIZE_UNSET
    heightDp >= 354f -> SAMSUNG_SIZE_EXTRA_LARGE
    else -> SAMSUNG_SIZE_LARGE
}

private fun publishExactWidgetSize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
    if (view.appWidgetId < 0) return
    val options = exactWidgetSizeOptions(widthDp, heightDp)
    // Always written, 0 included: options are merged, so a value from the unfolded screen would otherwise outlive it.
    options.putInt(OPTION_SAMSUNG_WIDGET_SIZE, samsungWidgetSize(widthDp, heightDp,
        view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE))
    val current = runCatching { AppWidgetManager.getInstance(view.context).getAppWidgetOptions(view.appWidgetId) }.getOrNull() ?: return
    val sameBounds = listOf(
        AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
        AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
        AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
        AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
    ).all { current.getInt(it) == options.getInt(it) }
    val currentSizes = current.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
    val nextSizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
    val sameSamsungSize = current.getInt(OPTION_SAMSUNG_WIDGET_SIZE) == options.getInt(OPTION_SAMSUNG_WIDGET_SIZE)
    if (!sameBounds || currentSizes != nextSizes || !sameSamsungSize) runCatching { view.updateAppWidgetOptions(options) }
}
