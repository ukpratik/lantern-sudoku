// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.platform

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** US-025: Settings › Rate on Google Play opens market://, or the https listing when no store app handles it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StoreListingTest {
    @Test
    fun uris() {
        assertThat(StoreListing.marketUri("a.b.play")).isEqualTo("market://details?id=a.b.play")
        assertThat(StoreListing.webUri("a.b.play")).isEqualTo("https://play.google.com/store/apps/details?id=a.b.play")
    }

    @Test
    fun opensTheMarketListingForThisApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context = object : android.content.ContextWrapper(app) {
            val started = mutableListOf<Intent>()
            override fun startActivity(intent: Intent) {
                started += intent
            }
        }
        assertThat(StoreListing.open(context, "a.b.play")).isTrue()
        assertThat(context.started.single().data.toString()).isEqualTo("market://details?id=a.b.play")
        assertThat(context.started.single().action).isEqualTo(Intent.ACTION_VIEW)
    }

    @Test
    fun fallsBackToTheWebListing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context = object : android.content.ContextWrapper(app) {
            val started = mutableListOf<Intent>()
            override fun startActivity(intent: Intent) {
                if (intent.data?.scheme == "market") throw android.content.ActivityNotFoundException()
                started += intent
            }
        }
        assertThat(StoreListing.open(context, "a.b.play")).isTrue()
        assertThat(context.started.single().data.toString()).isEqualTo("https://play.google.com/store/apps/details?id=a.b.play")
    }

    @Test
    fun silentWhenNothingCanOpenIt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context = object : android.content.ContextWrapper(app) {
            override fun startActivity(intent: Intent): Unit = throw android.content.ActivityNotFoundException()
        }
        assertThat(StoreListing.open(context, "a.b.play")).isFalse()
    }
}
