// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.ukpratik.lanternsudoku.nav

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.ukpratik.lanternsudoku.AppContainer
import io.github.ukpratik.lanternsudoku.feature.game.GameScreen
import io.github.ukpratik.lanternsudoku.feature.game.GameViewModel
import io.github.ukpratik.lanternsudoku.feature.home.HomeScreen
import io.github.ukpratik.lanternsudoku.feature.home.HomeViewModel
import io.github.ukpratik.lanternsudoku.feature.settings.SettingsScreen
import io.github.ukpratik.lanternsudoku.feature.settings.SettingsViewModel
import kotlinx.coroutines.flow.Flow
import androidx.activity.compose.LocalActivity
import io.github.ukpratik.lanternsudoku.engine.technique.Technique
import io.github.ukpratik.lanternsudoku.feature.learn.LearnPage
import io.github.ukpratik.lanternsudoku.feature.learn.LearnScreen
import io.github.ukpratik.lanternsudoku.feature.settings.LicencesScreen
import io.github.ukpratik.lanternsudoku.feature.support.SupportScreen
import io.github.ukpratik.lanternsudoku.feature.support.SupportViewModel
import io.github.ukpratik.lanternsudoku.platform.StoreListing
import io.github.ukpratik.lanternsudoku.platform.StoreReview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Home → Game(id) → Settings → Licences / Learn → Learn page. ViewModels come from [AppContainer] via `viewModelFactory` (ADR-007). After process death
 * the back stack restores `GameRoute(gameId)` and the Game ViewModel reloads that row (LLD §5).
 *
 * @param openGame games to open on top of Home (debug QA hooks); each emission navigates once.
 */
@Composable
fun LanternNavHost(container: AppContainer, openGame: Flow<Long>, nav: NavHostController = rememberNavController()) {
    val activity = LocalActivity.current
    LaunchedEffect(nav) {
        openGame.collect { id -> nav.navigate(GameRoute(id)) { popUpTo(HomeRoute) } }
    }
    NavHost(nav, startDestination = HomeRoute) {
        composable<HomeRoute> {
            val vm: HomeViewModel = viewModel(factory = viewModelFactory { initializer { HomeViewModel(container.gameRepository) } })
            HomeScreen(vm, onOpenGame = { nav.navigate(GameRoute(it)) }, onOpenSettings = { nav.navigate(SettingsRoute) })
        }
        composable<GameRoute> { entry ->
            val gameId = entry.toRoute<GameRoute>().gameId
            val vm: GameViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        GameViewModel(
                            gameId = gameId,
                            repository = container.gameRepository,
                            saveQueue = container.saveQueue,
                            settings = container.settingsRepository.settings,
                            now = SystemClock::elapsedRealtime,
                            coach = container.coachMarks,
                            onSolved = container.reviewPrompt::onPuzzleSolved,
                        )
                    }
                },
            )
            GameScreen(
                vm,
                onLeave = { nav.popBackStack(HomeRoute, inclusive = false) },
                onOpenGame = { id -> nav.navigate(GameRoute(id)) { popUpTo(HomeRoute) } },
                onOpenSettings = { nav.navigate(SettingsRoute) },
                onCompletionCelebrated = { summaryFree ->
                    // US-025: on the summary of a puzzle just solved, after its celebration (never mid-game, TC-192),
                    // and only while that summary is still free for it (checked before and after Play prepares).
                    activity?.let { a -> container.appScope.launch(Dispatchers.Main) { container.reviewPrompt.maybeAsk(a, summaryFree) } }
                },
            )
        }
        composable<SettingsRoute> {
            val vm: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(container.settingsRepository) } })
            SettingsScreen(
                vm,
                onBack = { nav.popBackStack() },
                onOpenLicences = { nav.navigate(LicencesRoute) },
                onOpenLearn = { nav.navigate(LearnRoute) },
                onOpenSupport = { nav.navigate(SupportRoute) },
                // US-025: play flavour only. Rating by hand means the app never asks again.
                onRateOnPlay = if (StoreReview.OFFERS_STORE_RATING) {
                    { context ->
                        StoreListing.open(context)
                        container.appScope.launch { container.reviewPrompt.onRateTappedManually() }
                    }
                } else {
                    null
                },
            )
        }
        composable<SupportRoute> {
            val vm: SupportViewModel = viewModel(factory = viewModelFactory { initializer { SupportViewModel(container.tipJar) } })
            SupportScreen(vm, onBack = { nav.popBackStack() })
        }
        composable<LicencesRoute> { LicencesScreen(onBack = { nav.popBackStack() }) }
        composable<LearnRoute> { LearnScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(LearnPageRoute(it.name)) }) }
        composable<LearnPageRoute> { entry ->
            val technique = Technique.valueOf(entry.toRoute<LearnPageRoute>().technique)
            LearnPage(technique, onBack = { nav.popBackStack() })
        }
    }
}
