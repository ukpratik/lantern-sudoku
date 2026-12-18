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
 */
fun interface ReviewPrompter {
    /**
     * Requests the review flow. Play decides whether it shows (per-account quota, nothing for people who already rated)
     * and never reports back whether it did or whether the player rated.
     */
    suspend fun launch(activity: Activity)

    companion object {
        val NONE = ReviewPrompter { }
    }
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
 * Asks for a rating when [ReviewPromptPolicy] allows (US-025). The request is recorded before the flow is launched, so
 * a quota-hidden dialog still counts as that day's ask; failures are silent. Called a moment after the completion
 * celebration of a puzzle just solved (never mid-game, never from a button).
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

    /** True when the review flow was requested (Play may still show nothing). */
    suspend fun maybeAsk(activity: Activity): Boolean = mutex.withLock {
        val state = settings.reviewState()
        if (!policy.shouldAsk(state, askedThisSession)) return@withLock false
        askedThisSession = true
        try {
            settings.recordReviewAsk(policy.todayEpochDay())
            prompter.launch(activity)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // storage or Play trouble: the player just doesn't see a dialog
            android.util.Log.i("ReviewPrompt", "Review ask skipped: ${e.javaClass.simpleName}")
        }
        true
    }
}
