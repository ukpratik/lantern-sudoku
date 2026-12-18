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
    private var launches = 0
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).get() }

    private fun settings(scope: CoroutineScope, name: String = "s") =
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { java.io.File(tmp.root, "$name.preferences_pb") })

    private fun prompt(settings: SettingsRepository, prompter: ReviewPrompter = ReviewPrompter { launches++ }, dbSolved: Int = 0) =
        ReviewPrompt(settings, ReviewPromptPolicy(today = { today }), prompter, existingSolved = { dbSolved })

    @Test
    fun asksFromTheSecondSolve_onceASession_andRecordsTheAsk() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, dbSolved = 1) // the first solve's DB count includes it
        p.onPuzzleSolved()
        assertThat(p.maybeAsk(activity)).isFalse() // 1 solved
        p.onPuzzleSolved()
        assertThat(s.reviewState().milestoneCount).isEqualTo(2)
        assertThat(p.maybeAsk(activity)).isTrue()
        assertThat(launches).isEqualTo(1)
        assertThat(s.reviewState()).isEqualTo(ReviewState(2, today.toEpochDay(), 1, false))

        p.onPuzzleSolved()
        today = today.plusDays(1)
        assertThat(p.maybeAsk(activity)).isFalse() // same session (process), even on a new day
        assertThat(launches).isEqualTo(1)
    }

    @Test
    fun onceADay_acrossSessions_andAtMostFiveTimes() = runTest {
        val s = settings(backgroundScope)
        prompt(s, dbSolved = 3).onPuzzleSolved()
        assertThat(s.reviewState().milestoneCount).isEqualTo(3) // seeded from the database once
        assertThat(prompt(s).maybeAsk(activity)).isTrue()
        assertThat(prompt(s).maybeAsk(activity)).isFalse() // a new session, the same day
        repeat(10) {
            today = today.plusDays(1)
            prompt(s).maybeAsk(activity) // one new session a day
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
        assertThat(p.maybeAsk(activity)).isFalse()
        assertThat(launches).isEqualTo(0)
        assertThat(s.reviewState().rateTappedManually).isTrue()
    }

    @Test
    fun silentWhenTheStoreFails_andTheAskStillCounts() = runTest {
        val s = settings(backgroundScope)
        val p = prompt(s, prompter = { error("no Play Store") }, dbSolved = 2)
        p.onPuzzleSolved()
        assertThat(p.maybeAsk(activity)).isTrue() // no exception escapes
        assertThat(s.reviewState().reviewAskCount).isEqualTo(1)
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
