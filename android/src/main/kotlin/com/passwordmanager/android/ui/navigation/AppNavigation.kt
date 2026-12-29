package com.passwordmanager.android.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.passwordmanager.android.R
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.ui.audit.SecurityAuditScreen
import com.passwordmanager.android.ui.generator.GeneratorScreen
import com.passwordmanager.android.ui.login.LoginScreen
import com.passwordmanager.android.ui.settings.CategoryManagementScreen
import com.passwordmanager.android.ui.settings.ChangeMasterPasswordScreen
import com.passwordmanager.android.ui.settings.ServerSettingsScreen
import com.passwordmanager.android.ui.settings.SettingsScreen
import com.passwordmanager.android.ui.settings.SshKeyManagementScreen
import com.passwordmanager.android.ui.sync.SyncDialog
import com.passwordmanager.android.ui.sync.SyncDialogs
import com.passwordmanager.android.ui.sync.SyncViewModel
import com.passwordmanager.android.ui.vault.EntryDetailScreen
import com.passwordmanager.android.ui.vault.EntryEditScreen
import com.passwordmanager.android.ui.vault.VaultListScreen
import com.passwordmanager.sync.EntryType
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * In-memory holder for a generated password, avoiding String storage in savedStateHandle
 * which could be persisted to disk. The char[] is consumed (wiped) on retrieval.
 */
object GeneratedPasswordHolder {
    private var password: CharArray? = null

    @Synchronized
    fun set(value: CharArray) {
        password?.fill('\u0000')
        password = value
    }

    @Synchronized
    fun consume(): CharArray? {
        val result = password
        password = null
        return result
    }
}

object Routes {
    const val LOGIN = "login"

    const val TAB_VAULT = "tab_vault"
    const val TAB_GENERATOR = "tab_generator"
    const val TAB_AUDIT = "tab_audit"
    const val TAB_SETTINGS = "tab_settings"

    // Écrans ouverts par-dessus un onglet, sans la barre du bas
    const val ENTRY_DETAIL = "entry_detail/{entryId}"
    const val ENTRY_EDIT = "entry_edit?entryId={entryId}&type={type}"

    /** Ouvert depuis une saisie : rend le mot de passe par [GeneratedPasswordHolder]. */
    const val GENERATOR = "generator"
    const val SERVER_SETTINGS = "server_settings"
    const val CHANGE_MASTER_PASSWORD = "change_master_password"
    const val CATEGORY_MANAGEMENT = "category_management"
    const val SSH_KEY_MANAGEMENT = "ssh_key_management"

    fun entryDetail(entryId: String) = "entry_detail/$entryId"
    fun entryEdit(entryId: String) = "entry_edit?entryId=$entryId"
    fun newEntry(type: EntryType) = "entry_edit?type=${type.name}"
}

enum class BottomNavTab(val route: String, val icon: ImageVector, @StringRes val label: Int) {
    VAULT(Routes.TAB_VAULT, Icons.Default.Shield, R.string.nav_vault),
    GENERATOR(Routes.TAB_GENERATOR, Icons.Default.Key, R.string.nav_generator),
    AUDIT(Routes.TAB_AUDIT, Icons.Default.Security, R.string.nav_audit),
    SETTINGS(Routes.TAB_SETTINGS, Icons.Default.Settings, R.string.nav_settings),
}

private val tabRoutes = BottomNavTab.entries.map { it.route }.toSet()

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val isUnlocked by SessionHolder.isUnlockedFlow.collectAsStateWithLifecycle()

    // Verrouiller ramène à l'ouverture, où qu'on soit.
    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val onTab = currentRoute in tabRoutes

    // Un seul pour toute l'appli : l'état se voit depuis le coffre et depuis les réglages.
    val syncViewModel: SyncViewModel = hiltViewModel()
    val syncState by syncViewModel.uiState.collectAsStateWithLifecycle()
    // Recouvert par les conflits : TalkBack ne doit pas y aller.
    val covered = onTab && syncState.dialog is SyncDialog.Conflicts
    val searchRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Les marges de la fenêtre sont prises par chaque écran (voir Layout.kt), et celle du bas par
        // la barre d'onglets quand elle est là : `consumeWindowInsets` évite de la compter deux fois.
        Scaffold(
            modifier = if (covered) Modifier.clearAndSetSemantics {} else Modifier,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (onTab) TabBar(currentRoute) { tab ->
                    if (tab.route == currentRoute) {
                        if (tab == BottomNavTab.VAULT) searchRequests.tryEmit(Unit)
                    } else {
                        navController.openTab(tab)
                    }
                }
            }
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = Routes.LOGIN,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                enterTransition = { fadeIn(tween(DURATION)) },
                exitTransition = { fadeOut(tween(DURATION)) }
            ) {
                composable(Routes.LOGIN) {
                    LoginScreen(
                        onLoginSuccess = {
                            navController.navigate(Routes.TAB_VAULT) { popUpTo(Routes.LOGIN) { inclusive = true } }
                        }
                    )
                }
                tabs(navController, syncViewModel, searchRequests)
                entryScreens(navController)
                settingsScreens(navController)
            }
        }
        // Une saisie ou une fiche ouverte n'est jamais recouverte : la question attend le retour.
        if (onTab) SyncDialogs(syncViewModel)
    }
}

@Composable
private fun TabBar(currentRoute: String?, onSelect: (BottomNavTab) -> Unit) {
    NavigationBar {
        BottomNavTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = currentRoute == tab.route,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
}

/**
 * Le coffre reste dessous : le retour y ramène, une seule fois. L'état des autres onglets n'est pas gardé,
 * car il survivrait au verrouillage.
 */
private fun NavHostController.openTab(tab: BottomNavTab) = navigate(tab.route) {
    popUpTo(Routes.TAB_VAULT)
    launchSingleTop = true
}

private fun NavGraphBuilder.tabs(
    navController: NavHostController,
    syncViewModel: SyncViewModel,
    searchRequests: MutableSharedFlow<Unit>
) {
    composable(Routes.TAB_VAULT) {
        val sync by syncViewModel.info.collectAsStateWithLifecycle()
        VaultListScreen(
            sync = sync,
            searchRequests = searchRequests,
            onOpen = { navController.navigate(Routes.entryDetail(it)) },
            onCreate = { navController.navigate(Routes.newEntry(it)) },
            onSyncDetails = syncViewModel::openDetails,
            onSyncAction = syncViewModel::perform,
            onLock = SessionHolder::lock
        )
    }
    composable(Routes.TAB_GENERATOR) { GeneratorScreen() }
    composable(Routes.TAB_AUDIT) {
        SecurityAuditScreen(onEntryClick = { navController.navigate(Routes.entryDetail(it)) })
    }
    composable(Routes.TAB_SETTINGS) {
        val sync by syncViewModel.info.collectAsStateWithLifecycle()
        SettingsScreen(
            sync = sync,
            onSyncDetails = syncViewModel::openDetails,
            onChangeMasterPassword = { navController.navigate(Routes.CHANGE_MASTER_PASSWORD) },
            onServer = { navController.navigate(Routes.SERVER_SETTINGS) },
            onManageCategories = { navController.navigate(Routes.CATEGORY_MANAGEMENT) },
            onManageSshKeys = { navController.navigate(Routes.SSH_KEY_MANAGEMENT) }
        )
    }
}

private fun NavGraphBuilder.entryScreens(navController: NavHostController) {
    overlay(Routes.ENTRY_DETAIL, listOf(navArgument("entryId") { type = NavType.StringType })) { entry ->
        val entryId = entry.arguments?.getString("entryId") ?: return@overlay
        EntryDetailScreen(
            entryId = entryId,
            onBack = { navController.popBackStack() },
            onEdit = { navController.navigate(Routes.entryEdit(entryId)) },
            onDeleted = { navController.popBackStack() },
            onDuplicated = { copyId ->
                navController.popBackStack()
                navController.navigate(Routes.entryDetail(copyId))
            }
        )
    }
    overlay(
        Routes.ENTRY_EDIT,
        listOf(
            navArgument("entryId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("type") { defaultValue = EntryType.PASSWORD.name }
        )
    ) { entry ->
        EntryEditScreen(
            entryId = entry.arguments?.getString("entryId"),
            newType = EntryType.valueOf(entry.arguments?.getString("type") ?: EntryType.PASSWORD.name),
            onBack = { navController.popBackStack() },
            onSaved = { navController.popBackStack() },
            onNavigateToGenerator = { navController.navigate(Routes.GENERATOR) }
        )
    }
    overlay(Routes.GENERATOR) {
        GeneratorScreen(
            onBack = { navController.popBackStack() },
            onUsePassword = { password ->
                GeneratedPasswordHolder.set(password)
                navController.popBackStack()
            }
        )
    }
}

private fun NavGraphBuilder.settingsScreens(navController: NavHostController) {
    overlay(Routes.SERVER_SETTINGS) {
        ServerSettingsScreen(
            onBack = { navController.popBackStack() },
            onManageSshKeys = { navController.navigate(Routes.SSH_KEY_MANAGEMENT) }
        )
    }
    overlay(Routes.CATEGORY_MANAGEMENT) { CategoryManagementScreen(onBack = { navController.popBackStack() }) }
    overlay(Routes.SSH_KEY_MANAGEMENT) { SshKeyManagementScreen(onBack = { navController.popBackStack() }) }
    overlay(Routes.CHANGE_MASTER_PASSWORD) {
        ChangeMasterPasswordScreen(
            onBack = { navController.popBackStack() },
            onChanged = { navController.popBackStack() }
        )
    }
}

/** Écran qui monte par-dessus l'onglet, et redescend au retour. */
private fun NavGraphBuilder.overlay(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit
) = composable(
    route = route,
    arguments = arguments,
    enterTransition = { slideInVertically(tween(DURATION)) { it } + fadeIn(tween(DURATION)) },
    exitTransition = { fadeOut(tween(DURATION)) },
    popEnterTransition = { fadeIn(tween(DURATION)) },
    popExitTransition = { slideOutVertically(tween(DURATION)) { it } + fadeOut(tween(DURATION)) },
    content = content
)

private const val DURATION = 300
