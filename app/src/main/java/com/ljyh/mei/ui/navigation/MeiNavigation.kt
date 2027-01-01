package com.ljyh.mei.ui.navigation

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.ljyh.mei.ui.screen.Screen
import kotlinx.serialization.Serializable

@Serializable
data class MeiRoute(
    val route: String,
    val tab: String = Screen.Home.route,
    val occurrence: Int = 0,
    val level: Int? = null,
) : NavKey {
    val contentKey: String get() = if (level == null) "$tab/$occurrence:$route"
        else "$tab/$level/$occurrence:$route"
    val isTabRoot: Boolean get() = route == tab && occurrence == 0
}

internal val LocalMeiRoute = staticCompositionLocalOf<MeiRoute?> { null }

internal fun String.navigationTab(): String = substringBefore('/')

internal fun String.navigationRoute(): String = substringAfter(':')

private fun String.navigationLevel(): Int? =
    substringBefore(':').substringAfter('/').substringBefore('/', missingDelimiterValue = "").toIntOrNull()

internal fun usesTabMotion(from: String, to: String): Boolean {
    if (from.navigationTab() != to.navigationTab()) return true
    val targetLevel = to.navigationLevel() ?: return false
    if (from == to || targetLevel == 0) return false
    val sourceLevel = from.navigationLevel()
    // An older saved detail has no level. Keep its existing key for page state restoration.
    return sourceLevel == targetLevel ||
        (sourceLevel == null && targetLevel == 1 && from.navigationRoute() != from.navigationTab())
}

class MeiNavBackStackEntry(
    val route: String,
    val savedStateHandle: SavedStateHandle,
)

class MeiNavigator(
    val context: Context,
    val backStack: NavBackStack<NavKey>,
    private val selectedTabState: MutableState<String> = mutableStateOf(Screen.Home.route),
    private val searchReturnTabState: MutableState<String> = mutableStateOf(Screen.Home.route),
) {
    private val savedStateHandles = mutableMapOf<MeiRoute, SavedStateHandle>()
    private var nextOccurrence = (backStack.filterIsInstance<MeiRoute>().maxOfOrNull(MeiRoute::occurrence) ?: 0) + 1

    var usesTabTransition by mutableStateOf(false)
        private set

    val selectedTab: String get() = selectedTabState.value
    val returnTab: String?
        get() = when (selectedTab) {
            Screen.Home.route -> null
            Screen.Search.route -> searchReturnTabState.value
            else -> Screen.Home.route
        }
    // Navigation state is read from many derived states and page headers during composition.
    // Cache the stack scans so each tab switch does one pass, not one per reader.
    private val selectedStackState = derivedStateOf { stackFor(selectedTabState.value) }
    private val currentEntryState = derivedStateOf { entryFor(selectedTabState.value) }

    internal val selectedStack: List<MeiRoute> get() = selectedStackState.value

    val currentEntry: MeiRoute? get() = currentEntryState.value
    val currentRoute: String? get() = currentEntryState.value?.route

    val currentBackStackEntry: MeiNavBackStackEntry?
        get() = currentEntry?.let(::backStackEntry)

    val previousBackStackEntry: MeiNavBackStackEntry?
        get() = selectedStack.dropLast(1).lastOrNull()?.let(::backStackEntry)

    internal fun backStackEntry(entry: MeiRoute): MeiNavBackStackEntry =
        MeiNavBackStackEntry(entry.route, handleFor(entry))

    // Mutations must not observe the cached snapshot of this tab: read the live stack.
    private fun stackFor(tab: String): List<MeiRoute> =
        backStack.filterIsInstance<MeiRoute>().filter { it.tab == tab }

    private fun entryFor(tab: String): MeiRoute? =
        backStack.asReversed().firstOrNull { (it as? MeiRoute)?.tab == tab } as? MeiRoute

    fun navigate(route: String) {
        val tab = selectedTab
        if (entryFor(tab)?.route == route) return
        usesTabTransition = false
        addDetail(route, stackFor(tab).size)
    }

    fun navigateTopLevel(route: String) {
        if (selectedTab != route) {
            usesTabTransition = true
            if (route == Screen.Search.route) searchReturnTabState.value = selectedTab
            val root = MeiRoute(route, tab = route)
            if (root !in backStack) backStack.add(root)
            selectedTabState.value = route
        } else {
            val stack = stackFor(route)
            if (stack.size > 1) {
                usesTabTransition = false
                stack.drop(1).forEach(::remove)
            } else {
                entryFor(route)?.let(::backStackEntry)?.savedStateHandle?.set("scrollToTop", true)
            }
        }
    }

    fun selectTabPage(tab: String, route: String) {
        val previous = entryFor(selectedTab)
        if (selectedTab != tab) navigateTopLevel(tab)
        val stack = stackFor(selectedTab)
        val existingPage = stack.getOrNull(1)?.route == route
        stack.drop(if (existingPage) 2 else 1).forEach(::remove)
        if (!existingPage) addDetail(route, level = 1)
        usesTabTransition = previous?.let { from ->
            entryFor(selectedTab)?.let { to -> usesTabMotion(from.contentKey, to.contentKey) }
        } == true
    }

    fun popBackStack(): Boolean {
        val stack = stackFor(selectedTab)
        if (stack.size > 1) {
            usesTabTransition = false
            remove(stack.last())
            return true
        }
        val destination = returnTab ?: return false
        usesTabTransition = true
        selectedTabState.value = destination
        return true
    }

    fun navigateUp(): Boolean = popBackStack()

    internal fun popTo(entry: MeiRoute): Boolean {
        val stack = stackFor(selectedTab)
        val index = stack.indexOf(entry)
        if (index !in 0 until stack.lastIndex) return false
        Snapshot.withMutableSnapshot {
            usesTabTransition = false
            stack.drop(index + 1).forEach(::remove)
        }
        return true
    }

    private fun addDetail(route: String, level: Int) {
        backStack.add(MeiRoute(route, selectedTab, nextOccurrence++, level))
    }

    private fun remove(entry: MeiRoute) {
        backStack.remove(entry)
        savedStateHandles.remove(entry)
    }

    private fun handleFor(entry: MeiRoute): SavedStateHandle =
        savedStateHandles.getOrPut(entry) { SavedStateHandle() }
}

internal fun allowsBottomNavigation(route: String?): Boolean {
    val path = route?.substringBefore('?')
    return when (path?.substringBefore('/')) {
        Screen.Search.route, Screen.SearchResult.route, Screen.Comment.route,
        Screen.PrivateConversation.route -> false
        else -> path != Screen.NeteaseWebLogin.route
    }
}

/**
 * Keeps Hilt ViewModels scoped to a NavDisplay entry, matching NavHost behavior.
 */
class MeiNavEntryViewModelStoreOwner(
    private val activity: androidx.activity.ComponentActivity,
    route: String = "",
) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory, SavedStateRegistryOwner {
    override val viewModelStore = ViewModelStore()
    private val entryLifecycle = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = entryLifecycle
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    private val arguments = android.os.Bundle().apply {
        val uri = android.net.Uri.parse("meilox://navigation/$route")
        uri.queryParameterNames.forEach { name ->
            if (name.length <= 100) uri.getQueryParameter(name)?.takeIf { it.length <= 8192 }?.let { putString(name, it) }
        }
    }
    init {
        controller.performAttach()
        enableSavedStateHandles()
        controller.performRestore(null)
        entryLifecycle.currentState = Lifecycle.State.CREATED
    }
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = activity.defaultViewModelProviderFactory
    override val defaultViewModelCreationExtras
        get() = MutableCreationExtras(activity.defaultViewModelCreationExtras).apply {
            this[SAVED_STATE_REGISTRY_OWNER_KEY] = this@MeiNavEntryViewModelStoreOwner
            this[VIEW_MODEL_STORE_OWNER_KEY] = this@MeiNavEntryViewModelStoreOwner
            this[DEFAULT_ARGS_KEY] = arguments
        }

    fun clear() {
        entryLifecycle.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}
