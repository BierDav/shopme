package at.quickme.shopme.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import at.quickme.shopme.AppSession
import at.quickme.shopme.Platform
import at.quickme.shopme.devices.DevicesScreen
import at.quickme.shopme.list.ShoppingListScreen
import at.quickme.shopme.onboarding.BrokenScreen
import at.quickme.shopme.onboarding.StartingScreen
import at.quickme.shopme.onboarding.WelcomeScreen
import at.quickme.shopme.reduceMotion
import at.quickme.shopme.storage.Installation
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclassesOfSealed

/** Every destination. Polymorphic serialization lets the back stack survive on every platform. */
@Serializable
sealed interface Route : NavKey {
    /** Opening the database. */
    @Serializable data object Starting : Route

    // Onboarding
    @Serializable data object Welcome : Route
    @Serializable data class Broken(val error: String) : Route

    // Signed in
    @Serializable data object ShoppingList : Route
    @Serializable data object Devices : Route
}

@OptIn(ExperimentalSerializationApi::class)
private val navConfiguration = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) { subclassesOfSealed<Route>() }
    }
}

private const val UNDER_LAUNCH_SCREEN = "underLaunchScreen"

/** Replaces the whole back stack with [route] (never leaving it empty in between). */
fun NavBackStack<NavKey>.resetTo(route: Route) {
    add(route)
    while (size > 1) removeAt(0)
}

@Composable
fun ShopmeNavigation(platform: Platform) {
    val backStack = rememberNavBackStack(navConfiguration, Route.Starting)

    // A restored back stack outlives the process; the database handle does not. Start over
    // whenever this process hasn't opened the database yet.
    LaunchedEffect(Unit) {
        if (AppSession.installation == null && backStack.lastOrNull() != Route.Starting) {
            backStack.resetTo(Route.Starting)
        }
    }

    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val distance = with(LocalDensity.current) { 96.dp.roundToPx() } * direction
    val reduced = reduceMotion()
    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        // The launch screen opens up whatever comes next, so that must not move in as well.
        transitionSpec = {
            if (reduced || UNDER_LAUNCH_SCREEN in initialState.metadata) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                pageTransition(distance, forward = true)
            }
        },
        popTransitionSpec = { pageTransition(distance, forward = false, reduced = reduced) },
        predictivePopTransitionSpec = { pageTransition(distance, forward = false, reduced = reduced) },
        entryProvider = entryProvider {
            entry<Route.Starting>(metadata = mapOf(UNDER_LAUNCH_SCREEN to true)) {
                StartingScreen(platform) { installation ->
                    backStack.resetTo(
                        when (installation) {
                            Installation.Ready -> Route.ShoppingList
                            Installation.Empty -> Route.Welcome
                            is Installation.Broken -> Route.Broken(installation.error)
                        },
                    )
                }
            }
            entry<Route.Welcome> {
                WelcomeScreen(platform) { backStack.resetTo(Route.ShoppingList) }
            }
            entry<Route.Broken> { route ->
                BrokenScreen(route.error, onReset = { backStack.resetTo(Route.Welcome) })
            }
            entry<Route.ShoppingList> {
                ShoppingListScreen(onDevices = { backStack.add(Route.Devices) })
            }
            entry<Route.Devices> {
                DevicesScreen(
                    onRemoved = { backStack.resetTo(Route.Welcome) },
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                )
            }
        },
    )
}
