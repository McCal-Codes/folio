package com.mccal.folio

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A notification as shown in Folio's Notification Center. */
data class NotificationItem(val key: String, val packageName: String, val appLabel: String, val icon: Bitmap?,
    val title: String?, val text: String?, val postTime: Long, val clearable: Boolean,
    val contentIntent: android.app.PendingIntent?,
    /** Messaging notifications: whether quick reply / mark-as-read are offered by the app. */
    val canReply: Boolean = false, val canMarkRead: Boolean = false, val channelId: String? = null,
    /** From Android's ranking, for sections: how loud the channel is ([IMPORTANCE_UNKNOWN] when not ranked), and the flags below. */
    val importance: Int = IMPORTANCE_UNKNOWN, val conversation: Boolean = false, val ongoing: Boolean = false, val urgent: Boolean = false,
    /** For StandBy 2 notification dots and glow: accent color, lock-screen visibility, badge allowance, and DND/visual suppression. */
    val color: Int? = null, val visibility: Int = Notification.VISIBILITY_PUBLIC, val canShowBadge: Boolean = true, val silenced: Boolean = false,
    /** The profile it was posted for, null for the one Folio runs in: a Dual Messenger copy has the same package name as the original. */
    val user: android.os.UserHandle? = null,
    /** For badge numbers (see [UnreadCount]): a count Folio can trust for this notification alone, 0 when it cannot tell. Never message text. */
    val unread: Int = 0,
    /** Its group, and the count its group summary gives (a summary is never listed here), 0 when the summary has none. */
    val group: String? = null, val groupUnread: Int = 0,
    /** What the app says the notification is ([Notification.category]), for StandBy 2's marks by type of app. */
    val category: String? = null)

/** A messaging app's notification channel and whether Android pops it up itself (importance HIGH or above). */
data class MessageChannel(val packageName: String, val appLabel: String, val channelId: String, val channelName: String?, val importance: Int,
    /** False for other apps' notification channels (Brief pop-ups › Other Notifications). */
    val isMessage: Boolean = true) {
    val popsUp get() = importance >= android.app.NotificationManager.IMPORTANCE_HIGH
    fun settingsIntent(): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** What the side-rail island shows: now playing wins over ongoing progress. */
sealed interface IslandActivity {
    val packageName: String
    val title: String
    val icon: Bitmap?

    data class Media(override val packageName: String, override val title: String, val subtitle: String?,
        override val icon: Bitmap?, val playing: Boolean, val token: android.media.session.MediaSession.Token?,
        /** Album art (scaled down), when the app provides it. */
        val art: Bitmap? = null,
        val canSkipPrevious: Boolean = true,
        val canSkipNext: Boolean = true,
        val durationMs: Long = 0L,
        val positionMs: Long = 0L) : IslandActivity {
        /** Excluded from equality: a fresh controller object per query must not look like a change. */
        lateinit var controller: MediaController; internal set
    }

    data class Progress(override val packageName: String, override val title: String, val subtitle: String?,
        override val icon: Bitmap?, val fraction: Float?, val key: String) : IslandActivity

    /** Ongoing phone or VoIP call; [since] is when it started (for the running timer). */
    data class Call(override val packageName: String, override val title: String, override val icon: Bitmap?,
        val since: Long?, val key: String,
        /** Ringing (not yet answered). */
        val incoming: Boolean = false,
        /** Caller photo from the call notification, when the app provides one. */
        val avatar: Bitmap? = null,
        val canAnswer: Boolean = false, val canDecline: Boolean = false, val canHangUp: Boolean = false,
        val canMute: Boolean = false, val canSpeaker: Boolean = false,
        /** Android is already showing its own pop-up for this ringing call and Don't double up is on. */
        val systemBanner: Boolean = false) : IslandActivity {
        /** A ringing call opens Folio's card by itself, unless Android's own pop-up already shows Decline and Answer: then the
         *  island stays a pill and a tap opens the card, so the two never sit on top of each other. */
        val opensByItself get() = incoming && !systemBanner
    }

    /** Countdown timer or stopwatch from a chronometer notification. [base] is wall-clock millis. */
    data class Timer(override val packageName: String, override val title: String, override val icon: Bitmap?,
        val base: Long, val countDown: Boolean, val key: String) : IslandActivity

    /** Turn-by-turn navigation. */
    data class Navigation(override val packageName: String, override val title: String, val subtitle: String?,
        override val icon: Bitmap?, val key: String) : IslandActivity
}

/** Short-lived system moments the island briefly shows, like iPhone's Dynamic Island. */
sealed interface IslandEvent {
    data class Charging(val level: Int?) : IslandEvent
    data class Silent(val on: Boolean) : IslandEvent
    data class Focus(val on: Boolean) : IslandEvent
    data class Torch(val on: Boolean) : IslandEvent
    /** Bluetooth headphones or a speaker connected; [name] is the device's own name. */
    data class Bluetooth(val name: String?, val speaker: Boolean = false) : IslandEvent
    /**
     * A new message from any messaging app (OpenBubbles, WhatsApp, Signal, Messages...). With [alert], any other app's
     * notification shown the same way: [sender] is its title (or the app's name) and [avatar] its large icon.
     */
    data class Message(val key: String, val packageName: String, val appLabel: String, val sender: String, val text: String?,
        val avatar: Bitmap?, val appIcon: Bitmap?, val canReply: Boolean, val alert: Boolean = false) : IslandEvent
    /** Brief feedback from Folio itself ("Calendar is unavailable"), with the app's icon when it's about an app. */
    data class Notice(val text: String, val appIcon: Bitmap? = null, val action: NoticeAction? = null) : IslandEvent
}

/** A button on a notice, like Undo. It runs once; the notice then goes. */
class NoticeAction(val label: String, val run: () -> Unit)

/**
 * Reads ongoing activities (calls, timers, navigation, progress), the active media session, new messages and, when
 * turned on, other apps' new notifications. Nothing is stored or sent anywhere; the island simply mirrors what the
 * system already shows in the shade.
 */
class IslandListenerService : NotificationListenerService() {
    private var sessions: MediaSessionManager? = null
    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener { publish() }
    // All reading happens off the main thread, coalesced so bursts of posts cost one pass.
    private val worker = android.os.HandlerThread("folio-island").apply { start() }
    private val workerHandler = android.os.Handler(worker.looper)
    private val publishPass = Runnable { publishNow() }
    private val controllerCallbacks = mutableMapOf<android.media.session.MediaSession.Token, Pair<MediaController, MediaController.Callback>>()

    override fun onListenerConnected() {
        connected.value = true
        sessions = getSystemService(MediaSessionManager::class.java)
        runCatching { sessions?.addOnActiveSessionsChangedListener(sessionListener, component(this), workerHandler) }
        instance = this
        publish()
    }

    override fun onListenerDisconnected() {
        connected.value = false
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionListener) }
        workerHandler.removeCallbacks(publishPass) // a pass queued before access went must not publish it back
        clearControllerCallbacks()
        if (instance === this) instance = null
        clearPublished()
    }

    /** Set before anything is torn down, so a pass already running on the worker cannot register callbacks afterwards. */
    @Volatile private var destroyed = false

    override fun onDestroy() {
        destroyed = true
        workerHandler.removeCallbacksAndMessages(null)
        clearControllerCallbacks()
        worker.quitSafely()
        if (instance === this) instance = null
        clearPublished()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = publish()
    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        publish()
        // An alarm doesn't wait for the next pass: StandBy should be over Android's pop-up before it has slid in.
        if (AlarmControls.isRinging(sbn.packageName, sbn.notification)) workerHandler.post { ringingMutable.value = runCatching { currentRinging() }.getOrNull() }
        if (Messaging.isMessage(sbn.notification)) workerHandler.post { traced("message") { runCatching { announceMessage(sbn, rankingMap) } } }
        else if (isAlert(sbn)) workerHandler.post { traced("alert") { runCatching { announceAlert(sbn, rankingMap) } } }
    }

    /** Last alerting post time per notification key, so updates that don't alert don't pop up again. */
    private val announced = RecentMap<String, Long>(64)

    /** What each notification last popped up with, so an app re-posting the same warning doesn't pop up again. */
    private val shownContent = RecentMap<String, Pair<Int, Long>>(64)
    private fun isRepeat(key: String, title: String?, text: String?, posted: Long): Boolean {
        // The time the app itself posted goes into the signature: an app re-posting one warning keeps its own
        // `when`, while a person sending "ok" twice in a conversation makes a new notification with a new one —
        // and messaging apps reuse a single key per conversation, so without this the second "ok" never appeared.
        val signature = (title to text).hashCode() * 31 + posted.hashCode()
        val now = System.currentTimeMillis()
        val last = shownContent[key]
        if (last != null && last.first == signature && now - last.second < REPEAT_QUIET_MS) return true
        shownContent[key] = signature to now
        return false
    }

    /**
     * The rules every island pop-up follows: the app's own alert settings, Do Not Disturb, nothing old or repeated,
     * and (when [avoidDouble]) no second banner on top of Android's own pop-up.
     */
    private fun shouldPopUp(sbn: StatusBarNotification, rankingMap: RankingMap?, avoidDouble: Boolean): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName || sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (System.currentTimeMillis() - sbn.postTime > 10_000) return false
        val ranking = Ranking().takeIf { rankingMap?.getRanking(sbn.key, it) == true }
        if (ranking != null && (!ranking.matchesInterruptionFilter() || ranking.isSuspended ||
                ranking.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT)) return false
        // Android shows its own pop-up for high-importance channels; don't stack a second banner on it.
        if (ranking != null && ranking.importance >= android.app.NotificationManager.IMPORTANCE_HIGH && avoidDouble) return false
        val previous = announced[sbn.key]
        if (previous == sbn.postTime || (previous != null && n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)) return false
        announced[sbn.key] = sbn.postTime
        return true
    }

    /** Pops a new message into the island, following the app's own alert settings and Do Not Disturb. */
    private fun announceMessage(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        val n = sbn.notification
        if (!shouldPopUp(sbn, rankingMap, popUpSettings().avoidDouble)) return
        val style = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val last = style?.messages?.lastOrNull()
        // Our own reply echoed back into the conversation isn't news.
        if (style != null && last != null && (last.person == null || last.person?.name == style.user.name)) return
        val extras = n.extras
        val group = style?.conversationTitle?.toString()?.takeIf { style.isGroupConversation }
        val person = last?.person?.name?.toString() ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val sender = if (group != null && group != person) "$person · $group" else person
        val text = (last?.text ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        val avatar = pictureOf(last?.person?.icon?.let { runCatching { it.toIcon(this) }.getOrNull() })
            ?: pictureOf(n.getLargeIcon())
        IslandEvents.post(IslandEvent.Message(sbn.key, sbn.packageName, appLabel(sbn.packageName), sender, text, avatar,
            appIcon(sbn.packageName), Messaging.replyAction(n) != null))
    }
    /** Pops any other app's new notification into the island, when Other Notifications is on for that app. */
    private fun announceAlert(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        val settings = popUpSettings()
        if (!settings.alerts || sbn.packageName in settings.alertAppsOff) return
        if (!shouldPopUp(sbn, rankingMap, settings.avoidDouble)) return
        val n = sbn.notification
        val extras = n.extras
        val label = appLabel(sbn.packageName)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.takeIf { it.isNotBlank() }
        if (title == null && text == null) return
        // `when` is the app's own idea of when this was posted; postTime is Android's, and stands in when an app leaves it unset.
        if (isRepeat(sbn.key, title, text, n.`when`.takeIf { it > 0L } ?: sbn.postTime)) return
        val picture = pictureOf(n.getLargeIcon())
        IslandEvents.post(IslandEvent.Message(sbn.key, sbn.packageName, label, title ?: label, text, picture,
            appIcon(sbn.packageName), Messaging.replyAction(n) != null, alert = true))
    }

    /** A notification someone would want to see pop up: not media, a call, progress or a background service. */
    private fun isAlert(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName || sbn.isOngoing || !sbn.isClearable) return false
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE) != 0) return false
        if (n.category in QUIET_CATEGORIES || CallControls.isCall(n) || hasProgress(n)) return false
        if (n.extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("MediaStyle") == true) return false
        return n.extras.getCharSequence(Notification.EXTRA_TITLE) != null || n.extras.getCharSequence(Notification.EXTRA_TEXT) != null
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Swiping one away ends its quiet window: what comes back after that is new, not a re-post.
        shownContent.remove(sbn.key)
        publish()
    }
    // Fires when a channel's importance changes (e.g. its pop-up was turned off), so the settings list updates.
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = publish()

    private fun publish() {
        workerHandler.removeCallbacks(publishPass)
        workerHandler.postDelayed(publishPass, PUBLISH_COALESCE_MS)
    }

    private fun publishNow() {
        if (destroyed || !connected.value) return
        // Each step is named in a system trace (atrace view), so a pass that costs too much shows which part did.
        val controllers = traced("sessions") { runCatching { sessions?.getActiveSessions(component(this)) }.getOrNull().orEmpty() }
        traced("watch") { watch(controllers) } // every pass, so ended sessions are unregistered even during a call
        // The island shows one thing at a time (a call or timer comes before the music), but the Music widget shows the track
        // whatever else is going on, so the media is read on its own as well.
        val media = traced("media") { runCatching { currentMedia(controllers) }.getOrNull() }
        mediaMutable.value = media
        val ongoing = traced("ongoing") { runCatching { currentOngoing() }.getOrNull() }
        timerMutable.value = (ongoing as? IslandActivity.Timer) ?: traced("timer") { runCatching { currentTimer() }.getOrNull() }
        mutable.value = ongoing ?: media ?: traced("progress") { runCatching { currentProgress() }.getOrNull() }
        ringingMutable.value = traced("ringing") { runCatching { currentRinging() }.getOrNull() }
        notificationsMutable.value = traced("notifications") { runCatching { currentNotifications() }.getOrDefault(emptyList()) }
        traced("channels") { runCatching { rememberMessageChannels() } }
    }

    private inline fun <T> traced(step: String, block: () -> T): T {
        androidx.tracing.Trace.beginSection("Island:$step") // english-only
        try { return block() } finally { androidx.tracing.Trace.endSection() }
    }

    private data class PopUpSettings(val avoidDouble: Boolean, val alerts: Boolean, val alertAppsOff: Set<String>)

    private fun popUpSettings(): PopUpSettings = FolioSettingsBridge.liveState()?.let {
        PopUpSettings(it.messagesAvoidDouble, it.islandAlerts, it.islandAlertAppsOff)
    } ?: runCatching {
        val j = org.json.JSONObject(getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}") ?: "{}")
        PopUpSettings(j.optBoolean(SettingKeys.MESSAGES_AVOID_DOUBLE, true), j.optBoolean(SettingKeys.ISLAND_ALERTS, false),
            j.optJSONArray(SettingKeys.ISLAND_ALERT_APPS_OFF)?.let { a -> (0 until a.length()).map(a::getString).toSet() }.orEmpty())
    }.getOrDefault(PopUpSettings(avoidDouble = true, alerts = false, alertAppsOff = emptySet()))

    /**
     * Which apps' channels Folio has seen, and whether Android pops each up on its own: for the "turn off Android
     * pop-ups" helper and the Other Notifications app list in Settings.
     */
    private fun rememberMessageChannels() {
        val ranking = Ranking()
        val map = currentRanking ?: return
        val seen = activeNotifications.orEmpty().filter { it.packageName != packageName }
            .mapNotNull { sbn ->
                val message = Messaging.isMessage(sbn.notification)
                if (!message && !isAlert(sbn)) return@mapNotNull null
                if (!map.getRanking(sbn.key, ranking)) return@mapNotNull null
                val channel = ranking.channel ?: return@mapNotNull null
                MessageChannel(sbn.packageName, appLabel(sbn.packageName), channel.id, channel.name?.toString(), ranking.importance, message)
            }
        if (seen.isEmpty()) return
        messageChannelsMutable.value = messageChannelsMutable.value + seen.associateBy { "${it.packageName}|${it.channelId}" }
    }

    private fun currentNotifications(): List<NotificationItem> {
        val active = activeNotifications.orEmpty()
        // A group summary is not listed, but a count it carries stands for the whole group's badge.
        val summaryCounts = active.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 && it.notification.number > 0 }
            .associate { it.groupKey to it.notification.number }
        return active
        .filter { sbn ->
            val n = sbn.notification
            sbn.packageName != packageName && n.flags and Notification.FLAG_GROUP_SUMMARY == 0 && !isOverflowPlaceholder(sbn) &&
                (n.extras.getCharSequence(Notification.EXTRA_TITLE) != null || n.extras.getCharSequence(Notification.EXTRA_TEXT) != null)
        }
        .sortedByDescending { it.postTime }
        .map { sbn ->
            val n = sbn.notification
            val extras = n.extras
            val ranking = Ranking()
            val ranked = currentRanking?.getRanking(sbn.key, ranking) == true
            val lockOverride = if (ranked) ranking.lockscreenVisibilityOverride else Ranking.VISIBILITY_NO_OVERRIDE
            val effectiveVisibility = if (lockOverride != Ranking.VISIBILITY_NO_OVERRIDE && lockOverride < n.visibility) lockOverride else n.visibility
            val suppressedVisual = ranked && (ranking.suppressedVisualEffects and (
                android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS or
                    android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
                    android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT
                )) != 0
            val silenced = ranked && (!ranking.matchesInterruptionFilter() || ranking.isSuspended || suppressedVisual)
            NotificationItem(sbn.key, sbn.packageName, appLabel(sbn.packageName, sbn.user), appIcon(sbn.packageName, sbn.user),
                extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString(),
                sbn.postTime, sbn.isClearable, n.contentIntent,
                canReply = Messaging.replyAction(n) != null, canMarkRead = Messaging.markReadAction(n) != null,
                channelId = n.channelId, importance = if (ranked) ranking.importance else IMPORTANCE_UNKNOWN,
                conversation = ranked && ranking.isConversation,
                ongoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0,
                urgent = n.category in URGENT_CATEGORIES || (ranked && ranking.channel?.canBypassDnd() == true),
                color = n.color.takeIf { it != Notification.COLOR_DEFAULT },
                visibility = effectiveVisibility,
                canShowBadge = !ranked || ranking.canShowBadge(),
                silenced = silenced, user = sbn.user,
                unread = UnreadCount.of(n),
                group = sbn.groupKey.takeIf { sbn.isGroup }, groupUnread = summaryCounts[sbn.groupKey] ?: 0,
                category = n.category)
        }
    }

    /** Calls, alarms, timers and the like: never put in Quiet, whatever the channel's importance says. */
    private val URGENT_CATEGORIES = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_REMINDER,
        Notification.CATEGORY_EVENT, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_ERROR)

    /** Samsung's System UI posts a "1 more notification" stand-in for its own overflow; it isn't a real notification. */
    private fun isOverflowPlaceholder(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != "com.android.systemui") return false
        val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return false
        return OVERFLOW_TITLE.matches(title)
    }

    /** Calls, navigation and timers outrank media, as on iPhone. */
    private fun currentOngoing(): IslandActivity? {
        val ongoing = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.isOngoing && it.packageName != packageName }.sortedByDescending { it.postTime }
        fun title(sbn: StatusBarNotification) = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        // Calls first (ringing ones may not be marked ongoing), like iPhone.
        (runCatching { activeNotifications }.getOrNull().orEmpty().filter { it.packageName != packageName && CallControls.isCall(it.notification) }
            .sortedWith(compareByDescending<StatusBarNotification> { CallControls.isIncoming(it.notification) }.thenByDescending { it.postTime })
            .firstOrNull())?.let { sbn ->
            val n = sbn.notification
            val incoming = CallControls.isIncoming(n)
            val since = n.`when`.takeIf { !incoming && (n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) || it > 0) }
            val person = runCatching { androidx.core.os.BundleCompat.getParcelable(n.extras, Notification.EXTRA_CALL_PERSON, android.app.Person::class.java) }.getOrNull()
            val avatar = pictureOf(person?.icon)
                ?: pictureOf(n.getLargeIcon())
            return IslandActivity.Call(sbn.packageName, person?.name?.toString() ?: title(sbn) ?: getString(R.string.island_call), appIcon(sbn.packageName), since, sbn.key,
                incoming = incoming, avatar = avatar,
                canAnswer = CallControls.intent(n, CallControls.Kind.ANSWER) != null,
                canDecline = CallControls.intent(n, CallControls.Kind.DECLINE) != null,
                canHangUp = CallControls.intent(n, CallControls.Kind.HANG_UP) != null,
                canMute = CallControls.intent(n, CallControls.Kind.MUTE) != null,
                canSpeaker = CallControls.intent(n, CallControls.Kind.SPEAKER) != null,
                systemBanner = incoming && popsUpItself(sbn) && popUpSettings().avoidDouble)
        }
        ongoing.firstOrNull { it.notification.category == Notification.CATEGORY_NAVIGATION }?.let { sbn ->
            val extras = sbn.notification.extras
            return IslandActivity.Navigation(sbn.packageName, title(sbn) ?: getString(R.string.island_navigating),
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(), appIcon(sbn.packageName), sbn.key)
        }
        ongoing.firstOrNull { it.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) }?.let { sbn ->
            val n = sbn.notification
            return IslandActivity.Timer(sbn.packageName, title(sbn) ?: appLabel(sbn.packageName), appIcon(sbn.packageName),
                n.`when`, n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN), sbn.key)
        }
        return null
    }

    /** Whether Android shows its own pop-up for this notification (its channel is HIGH importance or above). */
    private fun popsUpItself(sbn: StatusBarNotification): Boolean = runCatching {
        val ranking = Ranking()
        currentRanking?.getRanking(sbn.key, ranking) == true && ranking.importance >= android.app.NotificationManager.IMPORTANCE_HIGH
    }.getOrDefault(false)

    /** The alarm, or the timer that ran out, that started ringing last. */
    private fun currentRinging(): RingingAlarm? {
        val sbn = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.packageName != packageName && AlarmControls.isRinging(it.packageName, it.notification) }.maxByOrNull { it.postTime } ?: return null
        val n = sbn.notification
        return RingingAlarm(sbn.key, sbn.packageName, n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            AlarmControls.ringing(sbn.packageName, n, getString(R.string.alarm_snooze), getString(R.string.alarm_stop)),
            shownLocked = n.visibility == Notification.VISIBILITY_PUBLIC)
    }

    private fun currentTimer(): IslandActivity.Timer? {
        val sbn = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.isOngoing && it.packageName != packageName && it.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && !CallControls.isCall(it.notification) }
            .maxByOrNull { it.postTime } ?: return null
        val n = sbn.notification
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: appLabel(sbn.packageName)
        return IslandActivity.Timer(sbn.packageName, title, appIcon(sbn.packageName),
            n.`when`, n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN), sbn.key)
    }

    /**
     * A paused session that nobody comes back to: some players (Spotify among them) keep their session alive long
     * after the app is gone, and the island was left showing a track whose buttons did nothing. Playing music is
     * always shown; a pause is held for a while, then let go. Reported on r/GalaxyFold, 18 Sep 2026.
     */
    private fun stillWorthShowing(controller: MediaController): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        val since = pausedSince.getOrPut(controller.packageName) { now }
        return now - since < PAUSED_KEEP_MS
    }

    private fun currentMedia(controllers: List<MediaController>): IslandActivity.Media? {
        // A session that has gone away takes its pause clock with it, so a player that comes back paused gets its
        // fifteen minutes again instead of being judged on a pause from an hour ago — and the map can't grow forever.
        pausedSince.keys.retainAll(controllers.map { it.packageName }.toSet())
        // Anything playing is not forgotten, so its pause clock starts again from zero next time it stops.
        controllers.filter { playbackIsLive(it.playbackState?.state) }
            .forEach { pausedSince.remove(it.packageName) }
        val order = controllers.filter { playbackIsLive(it.playbackState?.state) } +
            controllers.filter { it.playbackState?.state == PlaybackState.STATE_PAUSED && stillWorthShowing(it) }
        // One session without a title used to hide a perfectly good one behind it, so each is tried in turn.
        for (active in order) {
            val meta = active.metadata ?: continue
            val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: continue
            val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            val actions = active.playbackState?.actions ?: 0L
            val durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
            val positionMs = (active.playbackState?.position ?: 0L).coerceAtLeast(0L)
            return IslandActivity.Media(active.packageName, title, artist,
                appIcon(active.packageName), playbackIsLive(active.playbackState?.state), active.sessionToken,
                art = albumArt(active.packageName, title, artist, meta),
                canSkipPrevious = mediaSkipOffered(actions, PlaybackState.ACTION_SKIP_TO_PREVIOUS),
                canSkipNext = mediaSkipOffered(actions, PlaybackState.ACTION_SKIP_TO_NEXT),
                durationMs = durationMs,
                positionMs = positionMs)
                .also { it.controller = active }
        }
        return null
    }

    /** Cached per track so each playback update reuses one small bitmap (stable equality, no re-scaling). */
    private fun albumArt(pkg: String, title: String, artist: String?, meta: MediaMetadata): Bitmap? {
        val key = "$pkg|$title|$artist"
        artCache.get(key)?.let { return it }
        val source = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) ?: return null
        val scaled = runCatching {
            val max = 256
            if (source.width <= max && source.height <= max) source
            else Bitmap.createScaledBitmap(source, max, (max * source.height / source.width.coerceAtLeast(1)).coerceAtLeast(1), true)
        }.getOrNull() ?: return null
        artCache.put(key, scaled)
        return scaled
    }

    private fun currentProgress(): IslandActivity.Progress? {
        val sbn = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.isOngoing && it.packageName != packageName && hasProgress(it.notification) }
            .maxByOrNull { it.postTime } ?: return null
        val extras = sbn.notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progress = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: appLabel(sbn.packageName)
        return IslandActivity.Progress(sbn.packageName, title, extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            appIcon(sbn.packageName), if (!indeterminate && max > 0) (progress.toFloat() / max).coerceIn(0f, 1f) else null, sbn.key)
    }

    private fun hasProgress(n: Notification): Boolean {
        val extras = n.extras
        return extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) ||
            extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("ProgressStyle") == true
    }

    private fun watch(controllers: List<MediaController>) {
        val tokens = controllers.map { it.sessionToken }.toSet()
        // The worker thread changes this map and the main thread clears it when access goes, so both hold the same lock.
        synchronized(controllerCallbacks) {
            if (destroyed) return
            controllerCallbacks.keys.filter { it !in tokens }.forEach { token ->
                controllerCallbacks.remove(token)?.let { (controller, callback) -> controller.unregisterCallback(callback) }
            }
            controllers.filter { it.sessionToken !in controllerCallbacks }.forEach { controller ->
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
                    override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
                }
                controller.registerCallback(callback, workerHandler)
                controllerCallbacks[controller.sessionToken] = controller to callback
            }
        }
    }

    private fun clearControllerCallbacks() = synchronized(controllerCallbacks) {
        controllerCallbacks.values.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        controllerCallbacks.clear()
    }

    /**
     * A notification's picture (a sender, a large icon) at the island's size. One an app names by resource or address is kept, so an app
     * that updates its notification every second (a timer, a download) doesn't have the same picture decoded again every second.
     */
    private fun pictureOf(icon: android.graphics.drawable.Icon?): Bitmap? {
        icon ?: return null
        val key = runCatching {
            when (icon.type) {
                android.graphics.drawable.Icon.TYPE_RESOURCE -> "res:${icon.resPackage}:${icon.resId}"
                android.graphics.drawable.Icon.TYPE_URI, android.graphics.drawable.Icon.TYPE_URI_ADAPTIVE_BITMAP -> "uri:${icon.uri}"
                else -> null
            }
        }.getOrNull()
        key?.let(pictureCache::get)?.let { return it }
        return runCatching { icon.loadDrawable(this)?.toBitmap(96, 96) }.getOrNull()?.also { picture -> key?.let { pictureCache.put(it, picture) } }
    }

    private fun appIcon(pkg: String): Bitmap? = iconCache.get(pkg) ?: loadIcon(pkg)?.also { iconCache.put(pkg, it) }
    private fun loadIcon(pkg: String): Bitmap? = run {
        runCatching { packageManager.getApplicationIcon(pkg).toBitmap(96, 96) }.getOrNull()
    }

    private fun appLabel(pkg: String): String = labelCache.get(pkg) ?: runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg).also { labelCache.put(pkg, it) }

    /** The icon of [user]'s copy of the app. Android marks one in another profile, as on Home, so the two can be told apart. */
    private fun appIcon(pkg: String, user: android.os.UserHandle): Bitmap? {
        val key = BadgeKey.of(pkg, user)
        if (key == pkg) return appIcon(pkg)
        return iconCache.get(key) ?: runCatching {
            packageManager.getUserBadgedIcon(otherCopy(pkg, user)?.loadIcon(packageManager) ?: packageManager.getApplicationIcon(pkg), user).toBitmap(96, 96)
        }.getOrNull()?.also { iconCache.put(key, it) }
    }

    /** The name of [user]'s copy of the app, in Android's own words for the profile ("Work Messages"). */
    private fun appLabel(pkg: String, user: android.os.UserHandle): String {
        val key = BadgeKey.of(pkg, user)
        if (key == pkg) return appLabel(pkg)
        return labelCache.get(key) ?: runCatching {
            packageManager.getUserBadgedLabel(otherCopy(pkg, user)?.loadLabel(packageManager) ?: appLabel(pkg), user).toString()
        }.getOrDefault(pkg).also { labelCache.put(key, it) }
    }

    /** An app that may be installed only in another profile, where the package manager doesn't look. */
    private fun otherCopy(pkg: String, user: android.os.UserHandle) =
        runCatching { getSystemService(android.content.pm.LauncherApps::class.java).getApplicationInfo(pkg, 0, user) }.getOrNull()

    companion object {
        /** An unchanged notification re-posted within this time stays in Notification Center without popping up again. */
        private const val REPEAT_QUIET_MS = 30 * 60_000L
        private val messageChannelsMutable = MutableStateFlow<Map<String, MessageChannel>>(emptyMap())
        /** Messaging channels seen since Folio started (kept in memory only). */
        val messageChannels: StateFlow<Map<String, MessageChannel>> = messageChannelsMutable.asStateFlow()
        internal val notificationsMutable = MutableStateFlow<List<NotificationItem>>(emptyList())
        val notifications: StateFlow<List<NotificationItem>> = PrivateRecording.redact(ScreenshotMode.hide(notificationsMutable.asStateFlow(), emptyList())) { list, swapped ->
            list.map { redactNotification(it, swapped[it.packageName], PrivateRecording.notificationWord, PrivateRecording.neutral(it.packageName, swapped)) }
        }

        fun dismiss(key: String) { runCatching { instance?.cancelNotification(key) } }
        private fun find(key: String) = runCatching { instance?.activeNotifications?.firstOrNull { it.key == key } }.getOrNull()
        /** Answer, decline, hang up, mute or speaker through the call notification's own buttons. */
        internal fun callAction(context: Context, key: String, kind: CallControls.Kind): Boolean {
            val intent = find(key)?.notification?.let { CallControls.intent(it, kind) } ?: return false
            // Answering usually opens the in-call screen, so allow it to start from here.
            return sendAllowingLaunch(context, intent)
        }
        /** Presses one of a ringing alarm's own buttons; false if the alarm or that button is gone. */
        internal fun alarmAction(context: Context, alarm: RingingAlarm, button: AlarmButton): Boolean {
            if (alarm.key == IslandTester.ALARM_KEY) { IslandTester.clear(context); return true }
            if (alarm.key == IslandTester.DEAF_KEY) return false
            val n = find(alarm.key)?.notification ?: return false
            if (button.index >= 0) return sendAllowingLaunch(context, AlarmControls.intent(n, button))
            // Asked for only while that same alarm or timer still rings, so nothing else is snoozed or stopped.
            val request = AlarmControls.samsungRequest(alarm.packageName, n, button) ?: return false
            return runCatching { context.startActivity(request) }.isSuccess
        }
        /** Quick reply through the app's own reply action; false if the notification or action is gone. */
        fun reply(context: Context, key: String, text: String): Boolean =
            find(key)?.notification?.let(Messaging::replyAction)?.let { Messaging.sendReply(context, it, text) } == true
        fun markRead(key: String): Boolean = find(key)?.notification?.let(Messaging::markReadAction)?.let(Messaging::send) == true
        /** Opens a notification by key (its own tap action, or the app). */
        fun openKey(context: Context, key: String, packageName: String) {
            if (!sendAllowingLaunch(context, find(key)?.notification?.contentIntent))
                context.packageManager.getLaunchIntentForPackage(packageName)
                    ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        fun dismissAll() { runCatching { instance?.cancelAllNotifications() } }
        /** Hides a notification for a while; Android brings it back afterwards. */
        fun snooze(key: String, millis: Long) { runCatching { instance?.snoozeNotification(key, millis) } }
        fun openNotification(context: Context, item: NotificationItem) {
            val sent = sendAllowingLaunch(context, item.contentIntent)
            if (!sent) context.packageManager.getLaunchIntentForPackage(item.packageName)
                ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        internal val mutable = MutableStateFlow<IslandActivity?>(null)
        /** Folio Dev's Island tester can put a made-up activity in front of the real one; in a public build it never does. */
        val activity: StateFlow<IslandActivity?> = PrivateRecording.redact(ScreenshotMode.hide(IslandTester.overlay(mutable.asStateFlow(), IslandTester.scope), null)) { current, swapped ->
            current?.let { redactActivity(it, swapped[it.packageName], PrivateRecording.neutral(it.packageName, swapped)) }
        }
        internal val mediaMutable = MutableStateFlow<IslandActivity.Media?>(null)
        /** The playing track whatever else the island is showing: for the Music widget, which is not the island. */
        // Private While Recording hides the playing track on Home too, not only in the island.
        val media: StateFlow<IslandActivity.Media?> = PrivateRecording.redact(ScreenshotMode.hide(mediaMutable.asStateFlow(), null)) { current, swapped ->
            current?.let { redactActivity(it, swapped[it.packageName], PrivateRecording.neutral(it.packageName, swapped)) as? IslandActivity.Media }
        }
        internal val timerMutable = MutableStateFlow<IslandActivity.Timer?>(null)
        /** The running timer whatever else the island is showing: for StandBy 2's timer row beside Now Playing. */
        val timer: StateFlow<IslandActivity.Timer?> = PrivateRecording.redact(ScreenshotMode.hide(timerMutable.asStateFlow(), null)) { current, swapped ->
            current?.let { redactActivity(it, swapped[it.packageName], PrivateRecording.neutral(it.packageName, swapped)) as? IslandActivity.Timer }
        }
        private val ringingMutable = MutableStateFlow<RingingAlarm?>(null)
        /** The alarm ringing now, for StandBy 2's own Snooze and Stop. */
        internal val ringing: StateFlow<RingingAlarm?> = PrivateRecording.redact(ScreenshotMode.hide(
            IslandTester.overlayAlarm(ringingMutable.asStateFlow()), null)) { current, _ -> current?.copy(title = "") }
        val connected = MutableStateFlow(false)
        /** Don't keep other apps' content (the island, the Music widget's track, notifications) once access is gone or the service ends. */
        internal fun clearPublished() {
            mutable.value = null
            mediaMutable.value = null
            timerMutable.value = null
            ringingMutable.value = null
            notificationsMutable.value = emptyList()
        }
        private const val PUBLISH_COALESCE_MS = 120L
        private val iconCache = android.util.LruCache<String, Bitmap>(64)
        private val artCache = android.util.LruCache<String, Bitmap>(8)
        private val pictureCache = android.util.LruCache<String, Bitmap>(32)
        /** When each app's playback was first seen paused, so a forgotten session doesn't sit in the island forever. */
        private val pausedSince = mutableMapOf<String, Long>()
        /** How long a paused track stays in the island: long enough to come back to, short enough not to be clutter. */
        private const val PAUSED_KEEP_MS = 15 * 60 * 1000L

        /**
         * Playback that is running, not stopped: buffering and connecting count, because a track that pauses to load
         * would otherwise drop out of the island and reappear a second later, once on every skip.
         */
        internal fun playbackIsLive(state: Int?) = state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING
        private val QUIET_CATEGORIES = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_STATUS, "stopwatch", "location_sharing", "workout")
        private val OVERFLOW_TITLE = Regex("^\\d+ more notifications?$", RegexOption.IGNORE_CASE)
        private val labelCache = android.util.LruCache<String, String>(128)

        /** Sends another app's PendingIntent so it may open even though Folio's window isn't in front (Android 14+ rule). */
        internal fun sendAllowingLaunch(context: Context, intent: android.app.PendingIntent?): Boolean = intent != null && runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val options = android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
                intent.send(context, 0, null, null, null, null, options)
            } else intent.send()
            true
        }.getOrDefault(false)
        private var instance: IslandListenerService? = null

        fun component(context: Context) = ComponentName(context, IslandListenerService::class.java)

        fun hasAccess(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.contains(component(context).flattenToString()) == true

        fun accessSettingsIntent(context: Context): Intent =
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens whatever the island is showing (the notification's own tap action, or the media app). */
        fun open(context: Context, activity: IslandActivity) {
            val service = instance
            val key = when (activity) {
                is IslandActivity.Progress -> activity.key
                is IslandActivity.Call -> activity.key
                is IslandActivity.Timer -> activity.key
                is IslandActivity.Navigation -> activity.key
                is IslandActivity.Media -> null
            }
            val pending = key?.let { k ->
                runCatching { service?.activeNotifications?.firstOrNull { it.key == k }?.notification?.contentIntent }.getOrNull()
            } ?: (activity as? IslandActivity.Media)?.controller?.sessionActivity
            val sent = sendAllowingLaunch(context, pending)
            if (!sent) context.packageManager.getLaunchIntentForPackage(activity.packageName)
                ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
    }
}
