// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.app.Activity
import android.content.Context

/** fdroid flavour (US-025, ADR-008): never asks for a rating and ships no Play library (TC-191). */
object StoreReview {
    /** No "Rate on Google Play" row: this build isn't from Google Play. */
    const val OFFERS_STORE_RATING = false

    @Suppress("UNUSED_PARAMETER")
    fun prompter(context: Context): ReviewPrompter = NoReviewPrompter
}

/** Nothing to prepare, so nothing is shown and no ask is recorded. */
object NoReviewPrompter : ReviewPrompter {
    override suspend fun prepare(activity: Activity): Any? = null

    override suspend fun show(activity: Activity, ticket: Any) = Unit
}
