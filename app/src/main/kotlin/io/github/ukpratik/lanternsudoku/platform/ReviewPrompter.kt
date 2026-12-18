// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.app.Activity
import io.github.ukpratik.lanternsudoku.data.ReviewState
import io.github.ukpratik.lanternsudoku.data.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * The store's rating dialog (US-025, LLD §4.12). play: Google Play In-App Review; fdroid: nothing (no proprietary
 * library, ADR-008). Whether to ask at all is [ReviewPromptPolicy]'s call, made before this is reached.
 *
 * Two steps, so [ReviewPrompt] can look at the screen again in between: [prepare] takes a moment (Play's
 * `requestReview` talks to the Play Store app), and by then the player may have left the summary.
 */
interface ReviewPrompter {
    /** Prepares the flow (Play: `requestReview`). Null when there is nothing to show; never throws for store trouble. */
    suspend fun prepare(activity: Activity): Any?

    /**
     * Launches the prepared flow (Play: `launchReview`). Play decides whether it shows (per-account quota, nothing for
     * people who already rated) and never reports back whether it did or whether the player rated.
     */
    suspend fun show(activity: Activity, ticket: Any)
}

/**
 * US-025 rules, pure so both flavours unit-test them: ask only after [minMilestone] solved puzzles, at most once per
 * calendar day ([today] is the injectable clock), at most once per session, never after [maxAsks] requests on this
 * install, and never again once the player rated on their own from Settings.
 */
class ReviewPromptPolicy(
    private val today: () -> LocalDate,
    val minMilestone: Int = MIN_SOLVED,
    val maxAsks: Int = MAX_ASKS,
) {
    constructor(clock: Clock) : this({ LocalDate.now(clock) })

    fun todayEpochDay(): Long = today().toEpochDay()

    fun shouldAsk(state: ReviewState, askedThisSession: Boolean): Boolean =
        !askedThisSession &&
            !state.rateTappedManually &&
            state.reviewAskCount < maxAsks &&
            state.milestoneCount >= minMilestone &&
            state.lastReviewAskEpochDay != todayEpochDay()

    companion object {
        /** From the 2nd solved puzzle on. */
        const val MIN_SOLVED = 2

        /** Requests per install; Google's own quota is per account and survives a reinstall. */
        const val MAX_ASKS = 5
    }
}

/**
 * Asks for a rating when [ReviewPromptPolicy] allows (US-025). Called a moment after the completion celebration of a
 * puzzle just solved (never mid-game, never from a button). Failures are silent.
 *
 * [maybeAsk] takes `summaryFree`: true only while the completion summary is the visible, resumed screen, with no sheet
 * or dialog over it and the player not moving on (New game, Close, Back). It is checked before the flow is prepared and
 * again after, right before it is shown (ISS-019, ISS-020). The ask (day + count, and this session's) is recorded only
 * when the flow is actually launched, so a skipped attempt uses up neither the day nor the cap.
 *
 * @param existingSolved the database's completed-game count, used once to seed [ReviewState.milestoneCount] on installs
 *   that solved puzzles before the counter existed.
 */
class ReviewPrompt(
    private val settings: SettingsRepository,
    private val policy: ReviewPromptPolicy,
    private val prompter: ReviewPrompter,
    private val existingSolved: suspend () -> Int,
) {
    private val mutex = Mutex()
    private var askedThisSession = false

    /** A puzzle was just solved: counts towards the milestone. */
    suspend fun onPuzzleSolved() = mutex.withLock { settings.recordPuzzleSolved(existingSolved) }

    /** Settings › Rate on Google Play was tapped: never ask again. */
    suspend fun onRateTappedManually() = mutex.withLock { settings.setRateTappedManually() }

    /** True when the review flow was launched (Play may still show nothing). */
    suspend fun maybeAsk(activity: Activity, summaryFree: () -> Boolean = { true }): Boolean = mutex.withLock {
        try {
            if (!summaryFree()) return@withLock false
            if (!policy.shouldAsk(settings.reviewState(), askedThisSession)) return@withLock false
            val ticket = prompter.prepare(activity) ?: return@withLock false
            // Preparing took a moment: the player may have tapped New game, opened a sheet or left the app meanwhile.
            if (!summaryFree()) return@withLock false
            askedThisSession = true
            settings.recordReviewAsk(policy.todayEpochDay())
            prompter.show(activity, ticket)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // storage or Play trouble: the player just doesn't see a dialog
            android.util.Log.i("ReviewPrompt", "Review ask skipped: ${e.javaClass.simpleName}")
            return@withLock askedThisSession // recorded only if it failed in or after show
        }
        true
    }
}
