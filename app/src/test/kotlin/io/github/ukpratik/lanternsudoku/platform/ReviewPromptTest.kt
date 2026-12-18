// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.app.Activity
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import io.github.ukpratik.lanternsudoku.data.ReviewState
import io.github.ukpratik.lanternsudoku.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** US-025 (TC-190), on both flavours: the coordinator counts solves, records each ask, and respects the policy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReviewPromptTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var today = LocalDate.of(2026, 12, 18)
    private var prepares = 0
    private var launches = 0
    private var summaryFree = true
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).get() }

    /** Fake store flow. [whilePreparing] runs while Play prepares the dialog (the player tapping New game, say). */
    private fun fakePrompter(failPrepare: Boolean = false, failShow: Boolean = false, whilePreparing: () -> Unit = {}) =
        object : ReviewPrompter {
            override suspend fun prepare(activity: Activity): Any? {
                prepares++
                if (failPrepare) error("no Play Store")
                whilePreparing()
                return "ticket"
            }

            override suspend fun show(activity: Activity, ticket: Any) {
                assertThat(ticket).isEqualTo("ticket")
                launches++
                if (failShow) error("launch failed")
            }
        }

    private suspend fun ReviewPrompt.ask() = maybeAsk(activity) { summaryFree }

    private fun settings(scope: CoroutineScope, name: String = "s") =
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { java.io.File(tmp.root, "$name.preferences_pb") })

    private fun prompt(settings: SettingsRepository, prompter: ReviewPrompter = fakePrompter(), dbSolved: Int = 0) =
        ReviewPrompt(settings, ReviewPromptPolicy(today = { today }), prompter, existingSolved = { dbSolved })

    @Test
    fun asksFromTheSecondSolve_onceASession_andRecordsTheAsk() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, dbSolved = 1) // the first solve's DB count includes it
        p.onPuzzleSolved()
        assertThat(p.ask()).isFalse() // 1 solved
        p.onPuzzleSolved()
        assertThat(s.reviewState().milestoneCount).isEqualTo(2)
        assertThat(p.ask()).isTrue()
        assertThat(launches).isEqualTo(1)
        assertThat(s.reviewState()).isEqualTo(ReviewState(2, today.toEpochDay(), 1, false))

        p.onPuzzleSolved()
        today = today.plusDays(1)
        assertThat(p.ask()).isFalse() // same session (process), even on a new day
        assertThat(launches).isEqualTo(1)
    }

    @Test
    fun onceADay_acrossSessions_andAtMostFiveTimes() = runTest {
        val s = settings(backgroundScope)
        prompt(s, dbSolved = 3).onPuzzleSolved()
        assertThat(s.reviewState().milestoneCount).isEqualTo(3) // seeded from the database once
        assertThat(prompt(s).ask()).isTrue()
        assertThat(prompt(s).ask()).isFalse() // a new session, the same day
        repeat(10) {
            today = today.plusDays(1)
            prompt(s).ask() // one new session a day
        }
        assertThat(launches).isEqualTo(5)
        assertThat(s.reviewState().reviewAskCount).isEqualTo(5)
    }

    @Test
    fun neverAgainAfterRatingByHand() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, dbSolved = 4)
        p.onPuzzleSolved()
        p.onRateTappedManually()
        assertThat(p.ask()).isFalse()
        assertThat(launches).isEqualTo(0)
        assertThat(s.reviewState().rateTappedManually).isTrue()
    }

    @Test
    fun silentWhenTheStoreFailsToPrepare_andNothingIsUsedUp() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, prompter = fakePrompter(failPrepare = true), dbSolved = 2)
        p.onPuzzleSolved()
        assertThat(p.ask()).isFalse() // no exception escapes
        assertThat(launches).isEqualTo(0)
        assertThat(s.reviewState().reviewAskCount).isEqualTo(0)
        assertThat(s.reviewState().lastReviewAskEpochDay).isNotEqualTo(today.toEpochDay())
    }

    @Test
    fun silentWhenTheDialogFailsToLaunch_andTheAskCounts() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, prompter = fakePrompter(failShow = true), dbSolved = 2)
        p.onPuzzleSolved()
        assertThat(p.ask()).isTrue() // launched (then failed): no exception escapes
        assertThat(s.reviewState().reviewAskCount).isEqualTo(1)
    }

    /** ISS-019 / ISS-020, the check before preparing: the summary isn't free, so Play isn't even asked. */
    @Test
    fun noAsk_andNothingUsedUp_whileTheSummaryIsNotFree() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, dbSolved = 2)
        p.onPuzzleSolved()
        summaryFree = false // in the background, a sheet open, or New game tapped
        assertThat(p.ask()).isFalse()
        assertThat(prepares).isEqualTo(0)
        assertThat(launches).isEqualTo(0)
        assertThat(s.reviewState()).isEqualTo(ReviewState(2, null, 0, false))

        summaryFree = true // the next solve the same day, same session, may still ask
        p.onPuzzleSolved()
        assertThat(p.ask()).isTrue()
        assertThat(launches).isEqualTo(1)
        assertThat(s.reviewState().reviewAskCount).isEqualTo(1)
    }

    /** ISS-019 / ISS-020, the check after preparing: the player moved on while Play prepared, so no dialog over it. */
    @Test
    fun noDialog_andNothingUsedUp_whenThePlayerMovedOnWhilePlayPrepared() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, prompter = fakePrompter(whilePreparing = { summaryFree = false }), dbSolved = 2)
        p.onPuzzleSolved()
        assertThat(p.ask()).isFalse()
        assertThat(prepares).isEqualTo(1)
        assertThat(launches).isEqualTo(0)
        assertThat(s.reviewState().reviewAskCount).isEqualTo(0)
        assertThat(s.reviewState().lastReviewAskEpochDay).isNotEqualTo(today.toEpochDay())

        summaryFree = true
        prompt(s).onPuzzleSolved()
        assertThat(prompt(s).ask()).isTrue() // the day and the cap were not used up
        assertThat(launches).isEqualTo(1)
    }

    @Test
    fun theSolvedCounterHasNoLimitAndOnlySeedsOnce() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, dbSolved = 40)
        p.onPuzzleSolved()
        p.onPuzzleSolved()
        assertThat(s.reviewState().milestoneCount).isEqualTo(41)
    }
}
