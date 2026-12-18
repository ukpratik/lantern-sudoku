// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.play.core.review.ReviewInfo
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview

/**
 * play flavour (US-025, ADR-008): the Play In-App Review flow. It talks to the Play Store app on the device over IPC;
 * the app itself needs no INTERNET permission (the release APK's permission gate stays empty, NFR-004).
 * Split into prepare (`requestReview`) and show (`launchReview`) so [ReviewPrompt] checks the screen in between.
 */
class PlayReviewPrompter(private val manager: ReviewManager) : ReviewPrompter {
    override suspend fun prepare(activity: Activity): Any? = try {
        manager.requestReview()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) { // no Play Store, not from Play, or quota: the player just doesn't see a dialog
        Log.i("ReviewPrompter", "Review flow unavailable: ${e.javaClass.simpleName}")
        null
    }

    override suspend fun show(activity: Activity, ticket: Any) {
        try {
            manager.launchReview(activity, ticket as ReviewInfo)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i("ReviewPrompter", "Review flow failed to launch: ${e.javaClass.simpleName}")
        }
    }
}

object StoreReview {
    /** Settings shows "Rate on Google Play". */
    const val OFFERS_STORE_RATING = true

    fun prompter(context: Context): ReviewPrompter = PlayReviewPrompter(ReviewManagerFactory.create(context))
}
