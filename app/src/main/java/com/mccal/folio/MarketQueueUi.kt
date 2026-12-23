package com.mccal.folio

import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.remember
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.DependencyPlan
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.MarketQueue
import com.mccal.folio.market.PlanProblem

/**
 * The changes lined up to confirm together. Held for the whole process, not by the screen, so folding, unfolding and
 * leaving the Market keep it; [SaveMarketQueue] also writes it into saved state, for when Android ends the process.
 */
internal object MarketQueueHolder {
    var queue by mutableStateOf(MarketQueue())
}

/**
 * Keeps [MarketQueueHolder] in the screen's saved state as text, and reads it back when the process was ended and
 * the holder starts empty. A fold rebuilds the activity but keeps the process, so the holder alone covers that.
 */
@Composable
internal fun SaveMarketQueue() {
    // A fixed key, so the queue is found again wherever the screen that saved it was in the tree.
    var saved by rememberSaveable(key = "market-queue") { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (MarketQueueHolder.queue.isEmpty() && saved.isNotEmpty()) MarketQueueHolder.queue = MarketQueue.decode(saved)
    }
    LaunchedEffect(MarketQueueHolder.queue) { saved = MarketQueueHolder.queue.encode() }
}

/**
 * "3 changes · Review", over the bottom of the store while anything is queued. TalkBack hears one button. With
 * Reduce Motion it appears and goes without sliding; nothing in it blinks or pulses.
 */
@Composable
internal fun MarketQueueBar(count: Int, onReview: () -> Unit, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val label = pluralStringResource(R.plurals.market_changes_queued_review, count, count)
    AnimatedVisibility(
        visible = count > 0,
        modifier = modifier,
        enter = if (reduceMotion) EnterTransition.None else slideInVertically(FolioMotion.spring(FolioMotion.Appear)) { it },
        exit = if (reduceMotion) ExitTransition.None else slideOutVertically(FolioMotion.spring(FolioMotion.Appear)) { it },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp)
                .clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.SheetSurface)
                .clickable(onClick = onReview)
                .heightIn(min = FolioRow.ACTION.dp).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp)
                .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onReview(); true } }
                .testTag("market-queue-bar"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // At least a 28 dp circle, and a pill when large text needs more room, so "24" never clips.
            Box(
                Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp).clip(CircleShape).background(LocalAccent.current.fill)
                    .padding(horizontal = FolioSpace.SMALL.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("$count", color = Color.White, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                pluralStringResource(R.plurals.market_n_changes, count, count),
                color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(start = FolioSpace.COMPACT.dp),
            )
            Text(stringResource(R.string.review), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A group's name in a sheet, read by TalkBack as a heading so the groups can be jumped between. */
@Composable
internal fun SheetHeading(text: String) {
    Box(Modifier.semantics { heading() }) { SheetGroupLabel(text) }
}

/** One package in a group: its name, a line under it, and optionally ✕ to take it out of the queue. */
/**
 * A queued change's row that shrinks and fades out when taken out, and only then leaves the queue, so the sheet closes up around it
 * instead of the rows below jumping. With Reduce Motion it goes at once.
 */
@Composable
private fun LeavingRow(id: String, onGone: () -> Unit, row: @Composable (leave: () -> Unit) -> Unit) = androidx.compose.runtime.key(id) {
    val reduce = LocalReduceMotion.current
    val state = remember { androidx.compose.animation.core.MutableTransitionState(true) }
    val gone by androidx.compose.runtime.rememberUpdatedState(onGone)
    LaunchedEffect(state.isIdle, state.currentState) { if (state.isIdle && !state.currentState) gone() }
    AnimatedVisibility(state, enter = EnterTransition.None,
        exit = if (reduce) ExitTransition.None
            else androidx.compose.animation.shrinkVertically(FolioMotion.spring(FolioMotion.Appear)) + androidx.compose.animation.fadeOut(FolioMotion.spring(FolioMotion.Appear)),
        label = "review-row") { row { state.targetState = false } }
}

@Composable
private fun QueueRow(title: String, detail: String?, onTakeOut: (() -> Unit)?, takeOutLabel: String?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).padding(start = FolioSpace.COMFY.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = FolioSpace.SMALL.dp).semantics(mergeDescendants = true) {}) {
            Text(title, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
            detail?.let { Text(it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp) }
        }
        if (onTakeOut != null) {
            Box(
                Modifier.sizeIn(minWidth = FolioRow.ACTION.dp, minHeight = FolioRow.ACTION.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = takeOutLabel, onClick = onTakeOut)
                    .semantics { contentDescription = takeOutLabel.orEmpty() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White.copy(alpha = .55f), modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * Everything queued, grouped the way it will happen: what you picked, what comes with it, updates and removals,
 * and first, anything that stops it. Confirm applies all of it as one change, or none of it.
 */
@Composable
internal fun MarketReviewSheet(
    queue: MarketQueue,
    plan: DependencyPlan?,
    problems: List<String>,
    installed: Map<String, InstalledPackage>,
    versionOf: (String) -> String?,
    onTakeOut: (String) -> Unit,
    onClear: () -> Unit,
    onConfirm: (DependencyPlan.Ready) -> Unit,
) {
    val ready = plan as? DependencyPlan.Ready
    val total = (ready?.steps?.size ?: 0) + (ready?.removing?.size ?: 0)
    // Taking something out shrinks the sheet instead of jumping it, and Confirm turns on as the plan becomes ready, not in one frame.
    val reduce = LocalReduceMotion.current
    val confirmOn = ready != null
    val confirmFill by androidx.compose.animation.animateColorAsState(if (confirmOn) LocalAccent.current.fill else Color.White.copy(alpha = .12f),
        if (reduce) androidx.compose.animation.core.snap() else FolioMotion.spring(FolioMotion.Firm), label = "review-confirm")
    val confirmInk by androidx.compose.animation.core.animateFloatAsState(if (confirmOn) 1f else .4f,
        if (reduce) androidx.compose.animation.core.snap() else FolioMotion.spring(FolioMotion.Firm), label = "review-confirm-ink")
    Column(Modifier.fillMaxWidth().then(if (reduce) Modifier else Modifier.animateContentSize(FolioMotion.spring(FolioMotion.Settle)))
        .verticalScroll(rememberScrollState()).padding(horizontal = FolioSpace.XL.dp).testTag("market-review-sheet")) {
        Text(
            pluralStringResource(R.plurals.market_review_n_changes, if (ready != null) total else queue.size, if (ready != null) total else queue.size),
            color = Color.White, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = FolioSpace.TINY.dp).semantics { heading() },
        )
        Text(
            when {
                ready == null -> stringResource(R.string.market_nothing_changes_until_sorted)
                ready.alsoInstalls.isEmpty() -> stringResource(R.string.market_checked_before_anything_changes)
                else -> pluralStringResource(R.plurals.market_plus_n_they_need, ready.alsoInstalls.size, ready.alsoInstalls.size)
            },
            color = Color.White.copy(alpha = .55f), fontSize = FolioType.COMPACT.sp, modifier = Modifier.padding(bottom = FolioSpace.SMALL.dp),
        )
        if (problems.isNotEmpty()) {
            SheetHeading(stringResource(R.string.market_cant_go_ahead))
            SheetGroup(Modifier.testTag("market-review-problems")) {
                problems.forEach { problem ->
                    Row(Modifier.padding(FolioSpace.COMFY.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FolioColors.Warning, modifier = Modifier.size(18.dp))
                        Text(problem, color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.padding(start = FolioSpace.SMALL.dp))
                    }
                }
            }
        }
        val takeOut = @Composable { name: String -> stringResource(R.string.market_take_1_s_out, name) }
        if (queue.installs.isNotEmpty()) {
            SheetHeading(stringResource(R.string.market_installs))
            SheetGroup {
                queue.installs.forEach { change ->
                    LeavingRow(change.id, { onTakeOut(change.id) }) { leave -> QueueRow(change.name, versionOf(change.listingKey), leave, takeOut(change.name)) }
                }
            }
        }
        ready?.alsoInstalls?.takeIf { it.isNotEmpty() }?.let { extras ->
            SheetHeading(stringResource(R.string.also_installs))
            SheetGroup(Modifier.testTag("market-review-also")) {
                extras.forEach { step ->
                    // Where it comes from, as the install sheet says: it can be a source other than the package's own.
                    val needs = step.neededBy?.let { stringResource(R.string.market_1_s_needs_it, it) }
                    QueueRow("${step.name} ${step.listing.version}", listOfNotNull(needs, step.listing.sourceLabel).joinToString(" · "), null, null)
                }
            }
        }
        if (queue.updates.isNotEmpty()) {
            SheetHeading(stringResource(R.string.updates))
            SheetGroup {
                queue.updates.forEach { change ->
                    val from = installed[change.id]?.version?.toString()
                    val to = versionOf(change.listingKey)
                    LeavingRow(change.id, { onTakeOut(change.id) }) { leave -> QueueRow(change.name, if (from != null && to != null) stringResource(R.string.market_1_s_to_2_s, from, to) else to, leave, takeOut(change.name)) }
                }
            }
        }
        if (queue.removals.isNotEmpty()) {
            SheetHeading(stringResource(R.string.market_removals))
            SheetGroup {
                queue.removals.forEach { change -> LeavingRow(change.id, { onTakeOut(change.id) }) { leave -> QueueRow(change.name, null, leave, takeOut(change.name)) } }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.clear),
                color = LocalAccent.current.ink, fontSize = FolioType.CALLOUT.sp,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp)).clickable(role = Role.Button, onClick = onClear)
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp)
                    .testTag("market-review-clear"),
            )
            val confirmLabel = pluralStringResource(R.plurals.market_confirm_n_changes, total, total)
            Text(
                if (ready != null) stringResource(R.string.market_confirm_n, total) else stringResource(R.string.confirm),
                color = Color.White.copy(alpha = confirmInk), fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(confirmFill)
                    .clickable(enabled = ready != null, role = Role.Button, onClickLabel = confirmLabel) { ready?.let(onConfirm) }
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = 22.dp, vertical = FolioSpace.MEDIUM.dp)
                    .testTag("market-review-confirm"),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** What stops a plan, as one sentence each. [nameOf] turns a package id into the name the store shows. */
internal fun planProblemText(context: android.content.Context, problem: PlanProblem, nameOf: (String) -> String): String = when (problem) {
    is PlanProblem.NotInSources -> context.getString(R.string.market_problem_not_in_sources, problem.neededBy, nameOf(problem.relation.id))
    is PlanProblem.SupporterOnly -> context.getString(R.string.market_problem_supporter_only, problem.neededBy, nameOf(problem.relation.id), problem.sourceLabel)
    is PlanProblem.ExternalApp -> context.getString(R.string.market_problem_external_app, problem.neededBy, problem.name)
    is PlanProblem.Unavailable ->
        if (problem.neededBy == nameOf(problem.relation.id)) context.getString(R.string.market_problem_target_unavailable, problem.neededBy, problem.reason)
        else context.getString(R.string.market_problem_unavailable, problem.neededBy, nameOf(problem.relation.id), problem.reason)
    is PlanProblem.TurnedOff -> context.getString(R.string.market_problem_turned_off, problem.neededBy, problem.installed.name)
    is PlanProblem.Conflict -> context.getString(R.string.market_problem_conflict, problem.first, problem.second)
    is PlanProblem.UpdateFirst -> context.getString(R.string.market_problem_update_first, problem.update, problem.blocked)
    // A slot is said in the same words everywhere it is refused.
    is PlanProblem.CannotInstall -> if (problem.verdict.reason == com.mccal.folio.market.CompatReason.EXCLUSIVE_SLOT) {
        context.getString(R.string.compat_exclusive_slot)
    } else {
        context.getString(R.string.market_problem_cannot_install, problem.name)
    }
    is PlanProblem.Cycle -> context.getString(R.string.market_problem_cycle, problem.ids.distinct().joinToString(transform = nameOf))
    is PlanProblem.TooDeep -> context.getString(R.string.market_problem_too_deep, problem.neededBy)
    is PlanProblem.Ambiguous -> context.getString(R.string.market_problem_ambiguous, problem.neededBy, nameOf(problem.relation.id), problem.sourceLabels.joinToString())
    PlanProblem.TooMany -> context.getString(R.string.market_problem_too_many, DependencyPlan.MAX_STEPS)
    is PlanProblem.StillNeeded -> context.getString(R.string.market_problem_still_needed, problem.removing, problem.neededBy)
    is PlanProblem.Older -> context.getString(R.string.market_problem_older, problem.name, problem.installed.text, problem.listing.text)
}

/** [planProblemText] for every problem in [plan], or nothing when it can go ahead. */
@Composable
internal fun planProblems(plan: DependencyPlan?, nameOf: (String) -> String): List<String> {
    val context = LocalContext.current
    return (plan as? DependencyPlan.Blocked)?.problems?.map { planProblemText(context, it, nameOf) }.orEmpty()
}
