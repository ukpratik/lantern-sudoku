// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import com.google.common.truth.Truth.assertThat
import io.github.ukpratik.lanternsudoku.data.ReviewState
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** US-025 (TC-190): the pure rate-prompt policy, with an injected clock. Runs on both flavours. */
class ReviewPromptPolicyTest {
    private val day = LocalDate.of(2026, 12, 18)
    private var today = day
    private val policy = ReviewPromptPolicy(today = { today })
    private val ready = ReviewState(milestoneCount = 2)

    @Test
    fun onlyFromTheSecondSolvedPuzzle_andWithNoUpperLimit() {
        assertThat(policy.shouldAsk(ReviewState(milestoneCount = 0), false)).isFalse()
        assertThat(policy.shouldAsk(ReviewState(milestoneCount = 1), false)).isFalse()
        assertThat(policy.shouldAsk(ReviewState(milestoneCount = 2), false)).isTrue()
        assertThat(policy.shouldAsk(ReviewState(milestoneCount = 3), false)).isTrue()
        assertThat(policy.shouldAsk(ReviewState(milestoneCount = Int.MAX_VALUE), false)).isTrue()
    }

    @Test
    fun atMostOncePerCalendarDay() {
        val askedToday = ready.copy(lastReviewAskEpochDay = day.toEpochDay(), reviewAskCount = 1)
        assertThat(policy.shouldAsk(askedToday, false)).isFalse()
        today = day.plusDays(1)
        assertThat(policy.shouldAsk(askedToday, false)).isTrue()
        assertThat(policy.shouldAsk(ready.copy(lastReviewAskEpochDay = day.minusDays(30).toEpochDay()), false)).isTrue()
    }

    @Test
    fun atMostOncePerSession() {
        assertThat(policy.shouldAsk(ready, askedThisSession = true)).isFalse()
    }

    @Test
    fun stopsAfterFiveAsks() {
        assertThat(policy.shouldAsk(ready.copy(reviewAskCount = 4, lastReviewAskEpochDay = day.minusDays(1).toEpochDay()), false)).isTrue()
        assertThat(policy.shouldAsk(ready.copy(reviewAskCount = 5, lastReviewAskEpochDay = day.minusDays(1).toEpochDay()), false)).isFalse()
        assertThat(policy.shouldAsk(ready.copy(reviewAskCount = 9), false)).isFalse()
        assertThat(ReviewPromptPolicy.MAX_ASKS).isEqualTo(5)
    }

    @Test
    fun stopsForeverOnceRatedByHand() {
        assertThat(policy.shouldAsk(ready.copy(milestoneCount = 50, rateTappedManually = true), false)).isFalse()
    }

    @Test
    fun theDayIsTheLocalCalendarDayOfTheInjectedClock() {
        // 23:30 UTC on 18 Dec is already 19 Dec in Kolkata (+05:30).
        val instant = Instant.parse("2026-12-18T23:30:00Z")
        val utc = ReviewPromptPolicy(Clock.fixed(instant, ZoneOffset.UTC))
        val kolkata = ReviewPromptPolicy(Clock.fixed(instant, ZoneId.of("Asia/Kolkata")))
        assertThat(utc.todayEpochDay()).isEqualTo(day.toEpochDay())
        assertThat(kolkata.todayEpochDay()).isEqualTo(day.toEpochDay() + 1)
        val askedOn18th = ready.copy(lastReviewAskEpochDay = day.toEpochDay(), reviewAskCount = 1)
        assertThat(utc.shouldAsk(askedOn18th, false)).isFalse()
        assertThat(kolkata.shouldAsk(askedOn18th, false)).isTrue()
    }
}
