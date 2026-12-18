// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.feature.game

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** US-025 (ISS-019, ISS-020): the summary is free for Play's rating dialog only when nothing else is going on. */
class ReviewMayShowTest {
    @Test
    fun freeOnlyWhileTheSummaryIsTheResumedScreen_withNothingOverIt_andThePlayerStaying() {
        assertThat(reviewMayShow(resumed = true, summaryComposed = true, overlayOpen = false, movedOn = false)).isTrue()
        assertThat(reviewMayShow(resumed = false, summaryComposed = true, overlayOpen = false, movedOn = false)).isFalse() // ISS-020: in the background
        assertThat(reviewMayShow(resumed = true, summaryComposed = false, overlayOpen = false, movedOn = false)).isFalse() // summary gone
        assertThat(reviewMayShow(resumed = true, summaryComposed = true, overlayOpen = true, movedOn = false)).isFalse() // ISS-019: Continue / Start new sheet
        assertThat(reviewMayShow(resumed = true, summaryComposed = true, overlayOpen = false, movedOn = true)).isFalse() // New game, Close or Back tapped
    }
}
