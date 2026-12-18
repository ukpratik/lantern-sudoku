// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.content.Context

/** fdroid flavour (US-025, ADR-008): never asks for a rating and ships no Play library (TC-191). */
object StoreReview {
    /** No "Rate on Google Play" row: this build isn't from Google Play. */
    const val OFFERS_STORE_RATING = false

    @Suppress("UNUSED_PARAMETER")
    fun prompter(context: Context): ReviewPrompter = ReviewPrompter.NONE
}
