// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ukpratik.lanternsudoku.engine.game.Rules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * The player's settings (LLD §2.2, US-023). Defaults: Show mistakes on, Mistake limit off (US-010), auto-cleanup on (US-006),
 * highlight same digit on, haptics on, timer shown (US-023); theme follows the system, High contrast and Larger digits off
 * (US-020, US-021).
 */
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val highContrast: Boolean = false,
    val largeDigits: Boolean = false,
    val showMistakes: Boolean = true,
    val mistakeLimit: Int = 0,
    val autoCleanupNotes: Boolean = true,
    val highlightSameDigit: Boolean = true,
    val haptics: Boolean = true,
    val showTimer: Boolean = true,
) {
    /** The reducer's view. v1.3: the limit is suspended while Show mistakes is off. */
    val rules: Rules get() = Rules(showMistakes = showMistakes, mistakeLimit = mistakeLimit, autoCleanup = autoCleanupNotes)

    companion object {
        val LIMIT_OPTIONS = listOf(0, 3, 5)
    }
}

/**
 * App bookkeeping kept next to the settings (LLD §2.2), never shown in Settings: coach-mark progress (US-024) and the
 * first launch's date. [coachMarks] is null until the first game decides it. The rate prompt's state is [ReviewState].
 */
data class AppMarks(val coachMarks: Int? = null, val firstLaunchEpochDay: Long? = null)

/**
 * The review bookkeeping kept in the settings DataStore (so Android backup carries it to a reinstall, NFR-010).
 *
 * @property milestoneCount puzzles solved, no upper limit.
 * @property lastReviewAskEpochDay local date of the last request, or null if never asked.
 * @property reviewAskCount requests made on this install (shown or not: Play doesn't say).
 * @property rateTappedManually the player opened the store listing from Settings › Rate on Google Play.
 */
data class ReviewState(
    val milestoneCount: Int = 0,
    val lastReviewAskEpochDay: Long? = null,
    val reviewAskCount: Int = 0,
    val rateTappedManually: Boolean = false,
)

/** Settings › Theme (US-020). Stored by name, so reordering never changes a saved choice. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

class SettingsRepository(private val store: DataStore<Preferences>) {
    private val prefs: Flow<Preferences> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e } // DataStore docs: read errors → defaults

    val settings: Flow<Settings> = prefs
        .map { p ->
            Settings(
                theme = ThemeMode.entries.firstOrNull { it.name == p[THEME] } ?: ThemeMode.SYSTEM,
                highContrast = p[HIGH_CONTRAST] ?: false,
                largeDigits = p[LARGE_DIGITS] ?: false,
                showMistakes = p[SHOW_MISTAKES] ?: true,
                mistakeLimit = (p[MISTAKE_LIMIT] ?: 0).takeIf { it in Settings.LIMIT_OPTIONS } ?: 0,
                autoCleanupNotes = p[AUTO_CLEANUP] ?: true,
                highlightSameDigit = p[HIGHLIGHT_SAME] ?: true,
                haptics = p[HAPTICS] ?: true,
                showTimer = p[SHOW_TIMER] ?: true,
            )
        }

    val marks: Flow<AppMarks> = prefs.map { p -> AppMarks(p[COACH_MARKS], p[FIRST_LAUNCH]) }

    /** US-025: the rate prompt's bookkeeping. In this DataStore, so backup and device transfer carry it (NFR-010). */
    val reviewState: Flow<ReviewState> = prefs.map { p ->
        ReviewState(
            milestoneCount = p[MILESTONE_COUNT] ?: 0,
            lastReviewAskEpochDay = p[LAST_REVIEW_ASK_DAY],
            reviewAskCount = p[REVIEW_ASK_COUNT] ?: 0,
            rateTappedManually = p[RATE_TAPPED_MANUALLY] ?: false,
        )
    }

    suspend fun reviewState(): ReviewState = reviewState.first()

    suspend fun marks(): AppMarks = marks.first()

    /** US-024: the bitmask of coach-mark tips seen or skipped (LLD §2.2 `coach_marks_done`). */
    suspend fun setCoachMarks(mask: Int) {
        store.edit { it[COACH_MARKS] = mask }
    }

    /** US-025 "never on the first day": the first launch's local date, recorded once. */
    suspend fun recordFirstLaunch(epochDay: Long) {
        store.edit { if (it[FIRST_LAUNCH] == null) it[FIRST_LAUNCH] = epochDay }
    }

    /**
     * US-025: one more puzzle solved. The first time, the counter starts from [existingSolved] (the database's count,
     * which already includes this puzzle) so players from before 1.0.5 keep their progress towards the milestone.
     */
    suspend fun recordPuzzleSolved(existingSolved: suspend () -> Int) {
        val seed = if (prefs.first()[MILESTONE_COUNT] == null) existingSolved().coerceAtLeast(1) else null
        store.edit { p ->
            val current = p[MILESTONE_COUNT]
            p[MILESTONE_COUNT] = when {
                current == null -> seed ?: 1
                current == Int.MAX_VALUE -> current
                else -> current + 1
            }
        }
    }

    /** US-025: the review flow was requested today (shown or not, Play decides and doesn't say). */
    suspend fun recordReviewAsk(epochDay: Long) {
        store.edit { p ->
            p[LAST_REVIEW_ASK_DAY] = epochDay
            p[REVIEW_ASK_COUNT] = (p[REVIEW_ASK_COUNT] ?: 0) + 1
            p.remove(LEGACY_LAST_REVIEW) // 1.0.1 to 1.0.3's 60-day timestamp, no longer read
        }
    }

    /** US-025: Settings › Rate on Google Play was tapped; the app never asks again. */
    suspend fun setRateTappedManually() {
        store.edit { it[RATE_TAPPED_MANUALLY] = true }
    }

    suspend fun setAutoCleanupNotes(on: Boolean) {
        store.edit { it[AUTO_CLEANUP] = on }
    }

    suspend fun setHighlightSameDigit(on: Boolean) {
        store.edit { it[HIGHLIGHT_SAME] = on }
    }

    suspend fun setShowTimer(on: Boolean) {
        store.edit { it[SHOW_TIMER] = on }
    }

    suspend fun setHaptics(on: Boolean) {
        store.edit { it[HAPTICS] = on }
    }

    suspend fun setShowMistakes(on: Boolean) {
        store.edit { it[SHOW_MISTAKES] = on }
    }

    suspend fun setMistakeLimit(limit: Int) {
        require(limit in Settings.LIMIT_OPTIONS) { "limit $limit" }
        store.edit { it[MISTAKE_LIMIT] = limit }
    }

    suspend fun setTheme(mode: ThemeMode) {
        store.edit { it[THEME] = mode.name }
    }

    suspend fun setHighContrast(on: Boolean) {
        store.edit { it[HIGH_CONTRAST] = on }
    }

    suspend fun setLargeDigits(on: Boolean) {
        store.edit { it[LARGE_DIGITS] = on }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme_mode")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val LARGE_DIGITS = booleanPreferencesKey("larger_digits")
        val SHOW_MISTAKES = booleanPreferencesKey("show_mistakes")
        val MISTAKE_LIMIT = intPreferencesKey("mistake_limit")
        val AUTO_CLEANUP = booleanPreferencesKey("auto_cleanup_notes")
        val HIGHLIGHT_SAME = booleanPreferencesKey("highlight_same_digit")
        val HAPTICS = booleanPreferencesKey("haptics")
        val SHOW_TIMER = booleanPreferencesKey("show_timer")
        val COACH_MARKS = intPreferencesKey("coach_marks_done")
        val FIRST_LAUNCH = longPreferencesKey("first_launch_epoch_day")
        val LEGACY_LAST_REVIEW = longPreferencesKey("last_review_prompt_at")
        val MILESTONE_COUNT = intPreferencesKey("milestoneCount")
        val LAST_REVIEW_ASK_DAY = longPreferencesKey("lastReviewAskEpochDay")
        val REVIEW_ASK_COUNT = intPreferencesKey("reviewAskCount")
        val RATE_TAPPED_MANUALLY = booleanPreferencesKey("rateTappedManually")
    }
}
