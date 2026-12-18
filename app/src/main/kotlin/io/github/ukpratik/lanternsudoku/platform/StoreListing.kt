// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/**
 * Settings › Rate on Google Play (play flavour only, [StoreReview.OFFERS_STORE_RATING]): opens the app's store listing in
 * the Play Store app, or in the browser when there is none. Plain intents, no Play library; the app itself still makes
 * no network connection (NFR-004).
 */
object StoreListing {
    fun marketUri(applicationId: String): String = "market://details?id=$applicationId"

    fun webUri(applicationId: String): String = "https://play.google.com/store/apps/details?id=$applicationId"

    /** True when something opened the listing. Silent otherwise. */
    fun open(context: Context, applicationId: String = context.packageName): Boolean {
        for (uri in listOf(marketUri(applicationId), webUri(applicationId))) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
                return true
            } catch (_: ActivityNotFoundException) {
                // next: the https listing
            } catch (_: SecurityException) {
                // next
            }
        }
        return false
    }
}
