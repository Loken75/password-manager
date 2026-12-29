package com.passwordmanager.android.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.navigation.NavGraph.Companion.findStartDestination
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
import com.passwordmanager.android.ui.settings.SettingsScreen
import com.passwordmanager.android.ui.sync.SyncDialog
import com.passwordmanager.android.ui.sync.SyncDialogs
import com.passwordmanager.android.ui.sync.SyncStatusBar
import com.passwordmanager.android.ui.sync.SyncViewModel
import com.passwordmanager.android.ui.settings.SshKeyManagementScreen
import com.passwordmanager.android.ui.vault.*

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

    // Tab routes
    const val TAB_VAULT = "tab_vault"
    const val TAB_GENERATOR = "tab_generator"
    const val TAB_AUDIT = "tab_audit"
    const val TAB_SETTINGS = "tab_settings"

    // Modal routes (no bottom bar)
    const val ENTRY_DETAIL = "entry_detail/{entryId}"
    const val ENTRY_EDIT = "entry_edit?entryId={entryId}"
    const val APP_DETAIL = "app_detail/{entryId}"
    const val APP_EDIT = "app_edit?entryId={entryId}"
    const val GENERATOR = "generator?returnPassword={returnPassword}"
    const val CHANGE_MASTER_PASSWORD = "change_master_password"
    const val CATEGORY_MANAGEMENT = "category_management"
    const val SSH_KEY_MANAGEMENT = "ssh_key_management"

    fun entryDetail(entryId: String) = "entry_detail/$entryId"
    fun entryEdit(entryId: String? = null) =
        if (entryId != null) "entry_edit?entryId=$entryId" else "entry_edit"
    fun appDetail(entryId: String) = "app_detail/$entryId"
    fun appEdit(entryId: String? = null) =
        if (entryId != null) "app_edit?entryId=$entryId" else "app_edit"
    fun generator(returnPassword: Boolean = false) = "generator?returnPassword=$returnPassword"
}

enum class BottomNavTab(
    val route: String,
    val icon: ImageVector,
    val labelResId: Int
) {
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

    // Navigate to login when session is locked
    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomNav = currentRoute in tabRoutes

    Scaffold(
        bottomBar = {
            if (showBottomNav) {
                NavigationBar {
                    BottomNavTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.labelResId)) }
                        )
                    }
                    // Logout action (not a destination): locks the session, which routes back to login
                    NavigationBarItem(
                        selected = false,
                        onClick = { SessionHolder.lock() },
                        icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_logout)) }
                    )
                }
            }
        }
    ) { outerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.LOGIN,
            modifier = Modifier.padding(outerPadding),
            enterTransition = { fadeIn(animationSpec = tween(300)) },
            exitTransition = { fadeOut(animationSpec = tween(300)) }
        ) {
            // ── Login ──
            composable(Routes.LOGIN) {
                LoginScreen(
                    onLoginSuccess = {
                        navController.navigate(Routes.TAB_VAULT) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    }
                )
            }

            // ── Tab: Vault (with sub-tabs for Passwords, Applications, Cards) ──
            composable(Routes.TAB_VAULT) {
                VaultTabHost(
                    onPasswordEntryClick = { entryId -> navController.navigate(Routes.entryDetail(entryId)) },
                    onNewPasswordEntry = { navController.navigate(Routes.entryEdit()) },
                    onAppEntryClick = { entryId -> navController.navigate(Routes.appDetail(entryId)) },
                    onNewAppEntry = { navController.navigate(Routes.appEdit()) }
                )
            }

            // ── Tab: Generator ──
            composable(Routes.TAB_GENERATOR) {
                GeneratorScreen(
                    onBack = {},
                    onUsePassword = null,
                    showBackNavigation = false
                )
            }

            // ── Tab: Audit ──
            composable(Routes.TAB_AUDIT) {
                SecurityAuditScreen(
                    onBack = {},
                    onEntryClick = { entryId ->
                        navController.navigate(Routes.entryDetail(entryId))
                    },
                    showBackNavigation = false
                )
            }

            // ── Tab: Settings ──
            composable(Routes.TAB_SETTINGS) {
                SettingsScreen(
                    onBack = {},
                    onChangeMasterPassword = {
                        navController.navigate(Routes.CHANGE_MASTER_PASSWORD)
                    },
                    onManageCategories = {
                        navController.navigate(Routes.CATEGORY_MANAGEMENT)
                    },
                    onManageSshKeys = {
                        navController.navigate(Routes.SSH_KEY_MANAGEMENT)
                    },
                    showBackNavigation = false
                )
            }

            // ── Modal: Entry Detail ──
            composable(
                route = Routes.ENTRY_DETAIL,
                arguments = listOf(navArgument("entryId") { type = NavType.StringType }),
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                exitTransition = { fadeOut(animationSpec = tween(300)) },
                popEnterTransition = { fadeIn(animationSpec = tween(300)) },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) { backStackEntry ->
                val entryId = backStackEntry.arguments?.getString("entryId") ?: return@composable
                EntryDetailScreen(
                    entryId = entryId,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Routes.entryEdit(entryId)) },
                    onDeleted = { navController.popBackStack() },
                    onDuplicated = { dupId ->
                        navController.popBackStack()
                        navController.navigate(Routes.entryDetail(dupId))
                    }
                )
            }

            // ── Modal: Entry Edit ──
            composable(
                route = Routes.ENTRY_EDIT,
                arguments = listOf(
                    navArgument("entryId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                exitTransition = { fadeOut(animationSpec = tween(300)) },
                popEnterTransition = { fadeIn(animationSpec = tween(300)) },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) { backStackEntry ->
                val entryId = backStackEntry.arguments?.getString("entryId")
                EntryEditScreen(
                    entryId = entryId,
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                    onNavigateToGenerator = {
                        navController.navigate(Routes.generator(returnPassword = true))
                    }
                )
            }

            // ── Modal: App Detail ──
            composable(
                route = Routes.APP_DETAIL,
                arguments = listOf(navArgument("entryId") { type = NavType.StringType }),
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                exitTransition = { fadeOut(animationSpec = tween(300)) },
                popEnterTransition = { fadeIn(animationSpec = tween(300)) },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) { backStackEntry ->
                val entryId = backStackEntry.arguments?.getString("entryId") ?: return@composable
                AppDetailScreen(
                    entryId = entryId,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Routes.appEdit(entryId)) },
                    onDeleted = { navController.popBackStack() },
                    onDuplicated = { dupId ->
                        navController.popBackStack()
                        navController.navigate(Routes.appDetail(dupId))
                    }
                )
            }

            // ── Modal: App Edit ──
            composable(
                route = Routes.APP_EDIT,
                arguments = listOf(
                    navArgument("entryId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                exitTransition = { fadeOut(animationSpec = tween(300)) },
                popEnterTransition = { fadeIn(animationSpec = tween(300)) },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) { backStackEntry ->
                val entryId = backStackEntry.arguments?.getString("entryId")
                AppEditScreen(
                    entryId = entryId,
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() }
                )
            }

            // ── Modal: Generator (return password mode) ──
            composable(
                route = Routes.GENERATOR,
                arguments = listOf(
                    navArgument("returnPassword") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                ),
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) { backStackEntry ->
                val returnPassword = backStackEntry.arguments?.getBoolean("returnPassword") ?: false
                GeneratorScreen(
                    onBack = { navController.popBackStack() },
                    showBackNavigation = true,
                    onUsePassword = if (returnPassword) { password ->
                        GeneratedPasswordHolder.set(password.copyOf())
                        password.fill('\u0000')
                        navController.popBackStack()
                    } else null
                )
            }

            // ── Modal: Category Management ──
            composable(
                route = Routes.CATEGORY_MANAGEMENT,
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) {
                CategoryManagementScreen(
                    onBack = { navController.popBackStack() }
                )
            }

            // ── Modal: SSH Key Management ──
            composable(
                route = Routes.SSH_KEY_MANAGEMENT,
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) {
                SshKeyManagementScreen(
                    onBack = { navController.popBackStack() }
                )
            }

            // ── Modal: Change Master Password ──
            composable(
                route = Routes.CHANGE_MASTER_PASSWORD,
                enterTransition = {
                    slideInVertically(initialOffsetY = { it }, animationSpec = tween(300)) + fadeIn(animationSpec = tween(300))
                },
                popExitTransition = {
                    slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                }
            ) {
                ChangeMasterPasswordScreen(
                    onBack = { navController.popBackStack() },
                    onChanged = { navController.popBackStack() }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultTabHost(
    onPasswordEntryClick: (String) -> Unit,
    onNewPasswordEntry: () -> Unit,
    onAppEntryClick: (String) -> Unit,
    onNewAppEntry: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    // Page switching is now driven by the top-bar VaultPageSelector dropdown
    // on each screen (swipe is still available via the pager).
    val onSelectPage: (Int) -> Unit = { index ->
        coroutineScope.launch { pagerState.animateScrollToPage(index) }
    }

    val syncViewModel: SyncViewModel = hiltViewModel()
    val syncInfo by syncViewModel.info.collectAsStateWithLifecycle()
    val onSyncNow: (() -> Unit)? = if (syncInfo != null) syncViewModel::syncNow else null
    val syncState by syncViewModel.uiState.collectAsStateWithLifecycle()
    // Recouvert par les conflits : TalkBack ne doit pas y aller.
    val covered = syncState.dialog is SyncDialog.Conflicts

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize()
                .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                when (page) {
                    0 -> VaultListScreen(
                        onEntryClick = onPasswordEntryClick,
                        onNewEntry = onNewPasswordEntry,
                        onSelectPage = onSelectPage,
                        isCurrentPage = pagerState.currentPage == 0,
                        onSyncNow = onSyncNow
                    )
                    1 -> AppListScreen(
                        onEntryClick = onAppEntryClick,
                        onNewEntry = onNewAppEntry,
                        onSelectPage = onSelectPage,
                        isCurrentPage = pagerState.currentPage == 1,
                        onSyncNow = onSyncNow
                    )
                }
            }
            syncInfo?.let { SyncStatusBar(it, onClick = syncViewModel::openDetails) }
        }
        SyncDialogs(syncViewModel)
    }
}
