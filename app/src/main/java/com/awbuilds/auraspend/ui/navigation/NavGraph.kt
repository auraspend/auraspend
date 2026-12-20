package com.awbuilds.auraspend.ui.navigation

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.awbuilds.auraspend.AuraSpendApp
import com.awbuilds.auraspend.R
import com.awbuilds.auraspend.data.ai.ModelDownloadManager
import com.awbuilds.auraspend.data.local.SmsMessageLookup
import com.awbuilds.auraspend.data.classification.AutoClassificationWorker
import com.awbuilds.auraspend.data.classification.AutoDetect
import com.awbuilds.auraspend.data.classification.BackgroundClassificationCoordinator
import com.awbuilds.auraspend.data.classification.DuplicateDetector
import com.awbuilds.auraspend.core.boundary
import com.awbuilds.auraspend.core.boundaryOrNull
import com.awbuilds.auraspend.data.local.BackupCrypto
import com.awbuilds.auraspend.data.local.BackupSerializer
import com.awbuilds.auraspend.data.local.CsvManager
import com.awbuilds.auraspend.domain.model.Transaction
import com.awbuilds.auraspend.domain.model.TransactionType
import com.awbuilds.auraspend.domain.repository.TransactionRepository
import com.awbuilds.auraspend.domain.usecase.ClassifyMessageUseCase
import com.awbuilds.auraspend.domain.usecase.SaveTransactionUseCase
import com.awbuilds.auraspend.ui.analytics.AnalyticsScreen
import com.awbuilds.auraspend.ui.budget.BudgetScreen
import com.awbuilds.auraspend.ui.budget.BudgetViewModel
import com.awbuilds.auraspend.ui.category.CategoryManagementScreen
import com.awbuilds.auraspend.ui.classification.ClassificationScreen
import com.awbuilds.auraspend.ui.classification.UnrecognizedSmsScreen
import com.awbuilds.auraspend.ui.classification.ClassificationViewIntent
import com.awbuilds.auraspend.ui.classification.ClassificationViewModel
import com.awbuilds.auraspend.ui.core.AuraAppChrome
import com.awbuilds.auraspend.ui.core.BackupPasswordDialog
import com.awbuilds.auraspend.ui.core.BackupPasswordMode
import com.awbuilds.auraspend.ui.core.TopLevelDestination
import com.awbuilds.auraspend.ui.core.UiError
import com.awbuilds.auraspend.ui.core.isNotificationPermissionNeeded
import com.awbuilds.auraspend.ui.core.rememberNotificationPermissionLauncher
import com.awbuilds.auraspend.ui.home.DashboardScreen
import com.awbuilds.auraspend.ui.home.DashboardViewModel
import com.awbuilds.auraspend.ui.onboarding.OnboardingScreen
import com.awbuilds.auraspend.ui.plan.PlanHubScreen
import com.awbuilds.auraspend.ui.recurring.RecurringScreen
import com.awbuilds.auraspend.ui.settings.LicenseScreen
import com.awbuilds.auraspend.ui.settings.SettingsScreen
import com.awbuilds.auraspend.ui.splash.SplashScreen
import com.awbuilds.auraspend.ui.theme.AppThemeMode
import com.awbuilds.auraspend.ui.transaction.NewTransactionScreen
import com.awbuilds.auraspend.ui.transaction.QuickAddSheet
import com.awbuilds.auraspend.ui.transaction.TransactionDetailScreen
import com.awbuilds.auraspend.ui.transaction.TransactionDetailViewModel
import com.awbuilds.auraspend.ui.transaction.TransactionListScreen
import com.awbuilds.auraspend.ui.transaction.TransactionListViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All navigation routes in one place. */
object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"

    // Top-level destinations (chrome visible).
    const val HOME = "home"

    /**
     * The Activity tab, as `navigate()` takes it — bare, no query string.
     *
     * The destination is registered with [ACTIVITY_PATTERN], whose `{…}`
     * placeholders are a *template*: passing that string to `navigate()` hands
     * Navigation the literal text "{categoryId}"/"{query}", which is exactly
     * how the Activity search box came to open pre-filled with `{query}` and
     * filtered to nothing (reported 2026-10-21), and why the tab could never
     * draw itself as selected. Both placeholders have defaults, so the bare
     * route matches the pattern and means "no filter".
     */
    val ACTIVITY: String = TopLevelDestination.ACTIVITY.navigateRoute

    /**
     * The Activity destination's registered pattern. For `composable()` and
     * for [topLevel] (a `NavDestination.route` is the pattern, never the
     * navigate string). **Never pass this to `navigate()`** — use [ACTIVITY]
     * or [activity].
     */
    val ACTIVITY_PATTERN: String = TopLevelDestination.ACTIVITY.route

    const val PLAN = "plan"
    const val INSIGHTS = "insights"

    // Pushed destinations.
    const val SETTINGS = "settings"
    const val ADD_TRANSACTION = "add_transaction"
    const val CLASSIFICATION = "classification"
    const val UNRECOGNIZED_SMS = "unrecognized-sms"
    const val BUDGETS = "budgets"
    const val SUBSCRIPTIONS = "subscriptions"
    const val CATEGORIES = "categories"
    const val LICENSES = "licenses"
    const val GOALS = "goals"
    const val TRANSACTION_DETAIL = "transaction/{transactionId}"

    fun transactionDetail(id: String) = "transaction/$id"

    /**
     * The Activity tab pre-filtered, for drill-downs (a category slice from
     * Insights, a merchant from the top list). Blank args mean "no filter", so
     * plain tab navigation stays untouched.
     */
    fun activity(categoryId: String? = null, query: String? = null): String =
        "activity?categoryId=${android.net.Uri.encode(categoryId.orEmpty())}" +
            "&query=${android.net.Uri.encode(query.orEmpty())}"

    val topLevel = setOf(HOME, ACTIVITY_PATTERN, PLAN, INSIGHTS)
}

/**
 * Builds a [ViewModelProvider.Factory] for a ViewModel that takes constructor arguments.
 *
 * Screens used to call `remember { DashboardViewModel(repository) }` directly, which meant the
 * ViewModel was *not* retained across configuration change: every rotation reset filters,
 * paging position and in-flight work, `onCleared()` never ran, and the internal coroutine
 * scope leaked for the life of the process. `viewModel(factory = ...)` scopes the instance to
 * the NavBackStackEntry, so state survives rotation and is cleared when the entry leaves
 * the back stack.
 */
private inline fun <reified VM : ViewModel> factoryOf(
    crossinline create: (CreationExtras) -> VM
): ViewModelProvider.Factory = viewModelFactory {
    // `initializer`'s receiver is the NavBackStackEntry's CreationExtras, so a
    // ViewModel can call `extras.createSavedStateHandle()` to persist
    // filter/draft/form state across process death. Destinations that do not
    // need it ignore the parameter.
    initializer { create(this) }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Page navigation is **instant, everywhere** (handoff 0080).
 *
 * There was a motion layer here before 0080: tab switches were already instant,
 * pushed screens slid in by an eighth of the width over 200 ms while the
 * outgoing page faded over 100 ms, and Back nudged the page an eighth of the
 * width and *then* cut — a nudge-then-blink. The owner asked for instant
 * navigation, so the whole layer is gone rather than retuned: one fewer thing
 * to composite is also the cheapest option on the mid-range phones this app
 * targets, which is the fill-rate finding from handoff 0064.
 */
@Composable
fun AuraSpendNavHost(
    repository: TransactionRepository,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeChanged: (AppThemeMode) -> Unit = {},
    dynamicColor: Boolean = false,
    onDynamicColorChanged: (Boolean) -> Unit = {},
    /** The picked ISO code, or null to follow the device locale. */
    currencyCode: String? = null,
    onCurrencyChanged: (String?) -> Unit = {},
    shortcutAction: String? = null,
    onShortcutHandled: () -> Unit = {}
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    // The queue row behind an SMS-detected transaction, for the original-message
    // card on the detail page.
    val smsMessageLookup = remember {
        SmsMessageLookup((context.applicationContext as? AuraSpendApp)?.database?.smsMessageDao())
    }
    val prefs = context.getSharedPreferences("auraspend_prefs", Context.MODE_PRIVATE)
    val startOnboarding = remember { !prefs.getBoolean("onboarding_completed", false) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showChrome = currentRoute in Routes.topLevel

    var showQuickAdd by remember { mutableStateOf(false) }
    var quickAddType by remember { mutableStateOf(TransactionType.EXPENSE) }
    val repositoryScope = rememberCoroutineScope()

    LaunchedEffect(shortcutAction, startOnboarding) {
        if (!startOnboarding && shortcutAction != null) {
            when (shortcutAction) {
                "quick_add" -> {
                    quickAddType = TransactionType.EXPENSE
                    showQuickAdd = true
                    onShortcutHandled()
                }
                "activity" -> {
                    navController.navigateToTab(Routes.ACTIVITY)
                    onShortcutHandled()
                }
                "classification" -> {
                    navController.navigate(Routes.CLASSIFICATION)
                    onShortcutHandled()
                }
            }
        }
    }

    AuraAppChrome(
        showChrome = showChrome,
        currentRoute = currentRoute,
        onNavigate = { navController.navigateToTab(it) },
        onAddClick = {
            quickAddType = TransactionType.EXPENSE
            showQuickAdd = true
        }
    ) {
        // **The four `None`s are load-bearing.** `navigation-compose`'s own
        // default is a 700 ms crossfade, so deleting a destination's transition
        // without pinning `None` here makes navigation slower, not instant —
        // and it fails silently. A JVM test cannot see it; the frame count on
        // a device is the evidence (handoff 0080).
        NavHost(
            navController = navController,
            startDestination = Routes.SPLASH,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None }
        ) {
            composable(Routes.SPLASH) {
                SplashScreen(
                    onAnimationFinished = {
                        val destination = if (startOnboarding) Routes.ONBOARDING else Routes.HOME
                        navController.navigate(destination) {
                            popUpTo(Routes.SPLASH) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingFlow(
                    repository = repository,
                    currencyCode = currencyCode,
                    onCurrencyChanged = onCurrencyChanged,
                    onFinished = {
                        prefs.edit().putBoolean("onboarding_completed", true).apply()
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    }
                )
            }

            // ── Top-level destinations ────────────────────────────────────────

            composable(Routes.HOME) {
                val dashboardViewModel = viewModel<DashboardViewModel>(
                    factory = factoryOf { _ ->
                        DashboardViewModel(
                            repository = repository,
                            unrecognizedSms = (context.applicationContext as? AuraSpendApp)?.unrecognizedSms
                        )
                    }
                )
                DashboardScreen(
                    viewModel = dashboardViewModel,
                    onNavigateToTransactions = { navController.navigateToTab(Routes.ACTIVITY) },
                    onQuickAdd = { type ->
                        quickAddType = type
                        showQuickAdd = true
                    },
                    onNavigateToAnalytics = { navController.navigateToTab(Routes.INSIGHTS) },
                    onNavigateToPlan = { navController.navigateToTab(Routes.PLAN) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenTransaction = { id -> navController.navigate(Routes.transactionDetail(id)) },
                    onOpenReviewQueue = { navController.navigate(Routes.UNRECOGNIZED_SMS) }
                )
            }

            composable(
                route = Routes.ACTIVITY_PATTERN,
                arguments = listOf(
                    navArgument("categoryId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("query") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { entry ->
                // Drill-down filters arrive as arguments; blank means the plain tab.
                val initialCategoryId = entry.arguments?.getString("categoryId")
                    ?.takeIf { it.isNotBlank() }
                val initialQuery = entry.arguments?.getString("query").orEmpty()
                val viewModel = viewModel<TransactionListViewModel>(
                    factory = factoryOf { extras ->
                        TransactionListViewModel(
                            repository,
                            initialCategoryId,
                            initialQuery,
                            extras.createSavedStateHandle()
                        )
                    }
                )
                val categories by repository.getAllCategories()
                    .collectAsState(initial = emptyList())

                TransactionListScreen(
                    viewModel = viewModel,
                    categories = categories,
                    onOpenTransaction = { id -> navController.navigate(Routes.transactionDetail(id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }

            composable(Routes.PLAN) {
                PlanHubScreen(
                    repository = repository,
                    onOpenBudgets = { navController.navigate(Routes.BUDGETS) },
                    onOpenSubscriptions = { navController.navigate(Routes.SUBSCRIPTIONS) },
                    onOpenGoals = { navController.navigate(Routes.GOALS) },
                    onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }

            composable(Routes.INSIGHTS) {
                val transactions by repository.getAllTransactions()
                    .collectAsState(initial = emptyList())
                val categories by repository.getAllCategories()
                    .collectAsState(initial = emptyList())
                AnalyticsScreen(
                    transactions = transactions,
                    categories = categories,
                    onBack = { navController.navigateToTab(Routes.HOME) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenCategory = { categoryId ->
                        navController.navigate(Routes.activity(categoryId = categoryId))
                    },
                    onOpenMerchant = { merchant ->
                        navController.navigate(Routes.activity(query = merchant))
                    }
                )
            }

            // ── Pushed destinations ───────────────────────────────────────────

            composable(Routes.SETTINGS) {
                SettingsDestination(
                    repository = repository,
                    navController = navController,
                    themeMode = themeMode,
                    onThemeChanged = onThemeChanged,
                    dynamicColor = dynamicColor,
                    onDynamicColorChanged = onDynamicColorChanged,
                    currencyCode = currencyCode,
                    onCurrencyChanged = onCurrencyChanged
                )
            }

            composable(Routes.UNRECOGNIZED_SMS) {
                val app = LocalContext.current.applicationContext as AuraSpendApp
                // Reads the same Flow the dashboard badge and this screen observe.
                // Deleting the row first means a file that fails to save loses
                // nothing the user had not already been shown.
                UnrecognizedSmsScreen(
                    repository = app.unrecognizedSms,
                    onBack = { navController.popBackStack() },
                    // Filing manually opens the same editor Smart Add uses, so
                    // the user supplies the fields rather than inheriting a guess
                    // the app already admitted it could not make. The row is
                    // dismissed either way — whether the user files it or not, the
                    // question has been answered, and leaving it would show the
                    // same unreadable message forever.
                    onFileManually = { message ->
                        repositoryScope.launch { app.unrecognizedSms.delete(message.id) }
                        navController.navigate(Routes.ADD_TRANSACTION)
                    }
                )
            }

            composable(Routes.CLASSIFICATION) {
                val categories by repository.getAllCategories()
                    .collectAsState(initial = emptyList())
                val viewModel = viewModel<ClassificationViewModel>(
                    factory = factoryOf { extras ->
                        ClassificationViewModel(
                            classifyMessageUseCase = ClassifyMessageUseCase(),
                            saveTransactionUseCase = SaveTransactionUseCase(repository),
                            // applicationContext, not the Activity: this ViewModel is now
                            // retained across configuration changes, so holding the Activity
                            // would leak it for as long as the screen is in the back stack.
                            context = context.applicationContext,
                            savedStateHandle = extras.createSavedStateHandle()
                        )
                    }
                )
                LaunchedEffect(categories) {
                    if (categories.isNotEmpty()) {
                        viewModel.handleIntent(ClassificationViewIntent.SetCategories(categories))
                    }
                }
                ClassificationScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.BUDGETS) {
                val viewModel = viewModel<BudgetViewModel>(
                    factory = factoryOf { extras ->
                        BudgetViewModel(repository, extras.createSavedStateHandle())
                    }
                )
                BudgetScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.LICENSES) {
                LicenseScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.SUBSCRIPTIONS) {
                RecurringScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.GOALS) {
                com.awbuilds.auraspend.ui.savings.SavingsGoalsScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.ADD_TRANSACTION) {
                NewTransactionScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.TRANSACTION_DETAIL,
                arguments = listOf(navArgument("transactionId") { type = NavType.StringType }),
            ) { entry ->
                val transactionId = entry.arguments?.getString("transactionId") ?: return@composable
                val app = context.applicationContext as? AuraSpendApp
                val viewModel = viewModel<TransactionDetailViewModel>(
                    factory = factoryOf { _ ->
                        TransactionDetailViewModel(
                            transactionId = transactionId,
                            repository = repository,
                            messageLookup = smsMessageLookup,
                            classificationMemory = app?.classificationMemory
                        )
                    }
                )
                TransactionDetailScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenTransaction = { id -> navController.navigate(Routes.transactionDetail(id)) }
                )
            }

            composable(Routes.CATEGORIES) {
                val scope = rememberCoroutineScope()
                val categories by repository.getAllCategories()
                    .collectAsState(initial = emptyList())
                // Category writes used to be fire-and-forget inside `launch`: a Room
                // failure propagated out of the coroutine and crashed the UI. They now
                // degrade to a typed reason rendered as a banner over the list, and
                // report whether the write landed so the calling dialog can close on
                // success and stay open on failure.
                var categoryError by remember { mutableStateOf<UiError?>(null) }
                CategoryManagementScreen(
                    categories = categories,
                    error = categoryError,
                    onErrorDismissed = { categoryError = null },
                    onSaveCategory = { category ->
                        val saved = boundary(TAG, false) {
                            repository.saveCategory(category)
                            true
                        }
                        categoryError = if (saved) null else UiError.SAVE_FAILED
                        saved
                    },
                    onDeleteCategory = { id ->
                        val deleted = boundary(TAG, false) {
                            repository.deleteCategory(id)
                            true
                        }
                        categoryError = if (deleted) null else UiError.DELETE_FAILED
                        deleted
                    },
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    if (showQuickAdd) {
        val categories by repository.getAllCategories().collectAsState(initial = emptyList())
        // A failed quick-add keeps the sheet open with its amount and merchant
        // intact; the banner inside the sheet says why nothing was saved. Closing it
        // first (the old order) made a lost write look identical to a saved one.
        var quickAddError by remember { mutableStateOf<UiError?>(null) }
        QuickAddSheet(
            categories = categories,
            initialType = quickAddType,
            error = quickAddError,
            onErrorDismissed = { quickAddError = null },
            onSave = { amount, categoryId, type, merchant, note, date ->
                repositoryScope.launch {
                    val saved = boundary(TAG, false) {
                        repository.saveTransaction(
                            Transaction(
                                amount = amount,
                                categoryId = categoryId,
                                note = note,
                                merchant = merchant,
                                date = date,
                                type = type
                            )
                        )
                        true
                    }
                    if (saved) {
                        quickAddError = null
                        showQuickAdd = false
                    } else {
                        quickAddError = UiError.SAVE_FAILED
                    }
                }
            },
            onSmartAdd = {
                quickAddError = null
                showQuickAdd = false
                navController.navigate(Routes.CLASSIFICATION)
            },
            onManualAdd = {
                quickAddError = null
                showQuickAdd = false
                navController.navigate(Routes.ADD_TRANSACTION)
            },
            onDismiss = { showQuickAdd = false }
        )
    }
}

/** Log tag for this graph's IO boundaries. */
private const val TAG = "NavGraph"

/** Onboarding + optional Google Drive restore (unchanged behavior, new route). */
@Composable
private fun OnboardingFlow(
    repository: TransactionRepository,
    currencyCode: String?,
    onCurrencyChanged: (String?) -> Unit,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraSpendApp
    val driveSyncManager = app.driveSyncManager
    val prefs = context.getSharedPreferences("auraspend_prefs", Context.MODE_PRIVATE)
    val scope = rememberCoroutineScope()

    // Resolved in composition so the text tracks configuration changes
    // (and the locale) rather than being read off LocalContext later.
    val signInFailedMessage = stringResource(R.string.onboarding_restore_signin_failed)
    val noBackupMessage = stringResource(R.string.onboarding_restore_no_backup)
    val restoreFailedMessage = stringResource(R.string.onboarding_restore_failed)
    val wrongPasswordMessage = stringResource(R.string.restore_password_wrong)

    var isRestoring by remember { mutableStateOf(false) }
    var restoreError by remember { mutableStateOf<String?>(null) }

    // An encrypted payload waits here while its password is typed; the dialog
    // below owns the prompt, this owns the payload. Legacy plaintext backups
    // never land here — they restore exactly as they did before encryption.
    var pendingRestorePayload by remember { mutableStateOf<String?>(null) }
    var restorePasswordError by remember { mutableStateOf<String?>(null) }
    var unlockBusy by remember { mutableStateOf(false) }

    /**
     * The atomic replace, from an already-plaintext payload: deserialize,
     * replace every table in one transaction, then mark onboarding complete.
     * Returns null on success or the message to show on failure.
     */
    val applyRestoredBackup: suspend (String) -> String? = { payload ->
        // Every step below is a boundary: a malformed backup, a revoked Drive
        // grant or a full disk must leave the user on onboarding with a message,
        // never a crash. BackupRestoreManager applies the whole replace inside a
        // single Room transaction, so a failure leaves the database untouched.
        val backup = boundaryOrNull("DriveRestore") { BackupSerializer.deserialize(payload) }
        val summary = backup?.let { app.backupRestoreManager.restore(it) }
        if (summary == null) {
            restoreFailedMessage
        } else {
            prefs.edit().putBoolean("onboarding_completed", true).apply()
            null
        }
    }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        scope.launch {
            val signedIn = driveSyncManager.handleSignInResult(result.data)
            if (!signedIn) {
                restoreError = signInFailedMessage
                return@launch
            }

            isRestoring = true
            val payload = boundaryOrNull("DriveRestore") { driveSyncManager.restoreLocalData() }
            when {
                payload == null -> {
                    isRestoring = false
                    restoreError = noBackupMessage
                }
                BackupCrypto.isEncrypted(payload) -> {
                    // Pause for the password; isRestoring drops so the dialog is
                    // not fighting the full-screen spinner for the screen.
                    isRestoring = false
                    restorePasswordError = null
                    pendingRestorePayload = payload
                }
                else -> {
                    val errorMessage = applyRestoredBackup(payload)
                    isRestoring = false
                    if (errorMessage != null) {
                        restoreError = errorMessage
                    } else {
                        onFinished()
                    }
                }
            }
        }
    }

    OnboardingScreen(
        onFinished = onFinished,
        currencyCode = currencyCode,
        onCurrencyChanged = onCurrencyChanged,
        onRestoreFromDrive = { signInLauncher.launch(driveSyncManager.getSignInIntent()) },
        isRestoring = isRestoring,
        restoreError = restoreError,
        onRestoreErrorDismissed = { restoreError = null }
    )

    pendingRestorePayload?.let { payload ->
        BackupPasswordDialog(
            mode = BackupPasswordMode.UNLOCK,
            confirmLabel = stringResource(R.string.action_restore),
            busy = unlockBusy,
            error = restorePasswordError,
            onConfirm = { password ->
                unlockBusy = true
                scope.launch {
                    // PBKDF2 at production iterations is ~1s of CPU; keep it off
                    // the main thread or the dialog janks while it verifies.
                    val decrypted = withContext(Dispatchers.IO) {
                        BackupCrypto.decrypt(payload, password)
                    }
                    unlockBusy = false
                    if (decrypted == null) {
                        restorePasswordError = wrongPasswordMessage
                    } else {
                        pendingRestorePayload = null
                        restorePasswordError = null
                        isRestoring = true
                        val errorMessage = applyRestoredBackup(decrypted)
                        isRestoring = false
                        if (errorMessage != null) {
                            restoreError = errorMessage
                        } else {
                            onFinished()
                        }
                    }
                }
            },
            onDismiss = {
                pendingRestorePayload = null
                restorePasswordError = null
            }
        )
    }
}

/** Settings keeps its own side effects (CSV, AI model, auto-detect) here. */
@Composable
private fun SettingsDestination(
    repository: TransactionRepository,
    navController: NavHostController,
    themeMode: AppThemeMode,
    onThemeChanged: (AppThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChanged: (Boolean) -> Unit,
    currencyCode: String?,
    onCurrencyChanged: (String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiModelState by ModelDownloadManager.state.collectAsState()
    val notificationPermissionLauncher = rememberNotificationPermissionLauncher()
    val snackbarHostState = remember { SnackbarHostState() }

    // ── Google Drive backup / restore ────────────────────────────────────────
    // Restore previously existed only in onboarding, so a user could bring data
    // back but never create a backup in the first place. Both actions live here
    // now. They share one sign-in launcher: without a signed-in account, the
    // requested action is remembered, sign-in runs, then the action continues.
    //
    // The sign-in API behind that launcher (`GoogleSignIn` in DriveSyncManager) is
    // deprecated in favour of Credential Manager and is pinned deliberately — see
    // ADR 0011 for why, and for what a migration would touch. Do not "upgrade" it
    // in passing: the `drive.file` scope and the per-flavor OAuth clients have to
    // survive the change.
    val app = context.applicationContext as AuraSpendApp
    val driveSyncManager = app.driveSyncManager
    val backupCreateManager = app.backupCreateManager

    // The review-queue row's count — the same flow the Home rail and the queue
    // screen itself observe.
    val reviewQueueCount by app.unrecognizedSms.observeCount()
        .collectAsState(initial = 0)

    // Messages are resolved in composition so they follow the locale.
    val backupDoneMessage = stringResource(R.string.settings_drive_backup_success)
    val backupFailedMessage = stringResource(R.string.settings_drive_backup_failed)
    val driveSignInFailedMessage = stringResource(R.string.onboarding_restore_signin_failed)
    val noBackupMessage = stringResource(R.string.onboarding_restore_no_backup)
    val restoreFailedMessage = stringResource(R.string.onboarding_restore_failed)
    val restoreDoneTemplate = stringResource(R.string.onboarding_restore_success)
    val wrongPasswordMessage = stringResource(R.string.restore_password_wrong)

    var driveBusy by remember { mutableStateOf(false) }
    var pendingDriveAction by remember { mutableStateOf<DriveAction?>(null) }

    // Password dialog states: CREATE gates every new backup, UNLOCK pauses an
    // encrypted restore between download and decrypt. Legacy plaintext backups
    // skip both — isEncrypted is false and they restore as they always have.
    var showBackupPasswordDialog by remember { mutableStateOf(false) }
    var pendingRestorePayload by remember { mutableStateOf<String?>(null) }
    var restorePasswordError by remember { mutableStateOf<String?>(null) }

    val runDriveBackup: suspend (String) -> Unit = { password ->
        driveBusy = true
        // Serialization and upload catch their own exceptions and report a
        // boolean, so a failure lands here as a message, never as a crash.
        // Key derivation is ~1s of CPU at production iterations: IO, not main.
        val json = backupCreateManager.createBackupJson()
        val payload = json?.let {
            withContext(Dispatchers.IO) { BackupCrypto.encrypt(it, password) }
        }
        val uploaded = payload != null && driveSyncManager.backupLocalData(payload)
        driveBusy = false
        snackbarHostState.showSnackbar(if (uploaded) backupDoneMessage else backupFailedMessage)
    }

    /** The replace half of a restore: payload is plaintext by this point. */
    val finishDriveRestore: suspend (String) -> Unit = { payload ->
        driveBusy = true
        val backup = boundaryOrNull("DriveRestore") { BackupSerializer.deserialize(payload) }
        val summary = backup?.let { app.backupRestoreManager.restore(it) }
        driveBusy = false
        val message = when {
            summary == null -> restoreFailedMessage
            else -> String.format(
                restoreDoneTemplate,
                summary.transactions,
                summary.categories,
                summary.savingsGoals
            )
        }
        snackbarHostState.showSnackbar(message)
    }

    val runDriveRestore: suspend () -> Unit = {
        driveBusy = true
        // Every step is a boundary and the replace itself is atomic, so a
        // malformed backup or a dropped connection leaves local data intact.
        val payload = boundaryOrNull("DriveRestore") { driveSyncManager.restoreLocalData() }
        driveBusy = false
        when {
            payload == null -> snackbarHostState.showSnackbar(noBackupMessage)
            BackupCrypto.isEncrypted(payload) -> {
                // Pause for the password; the dialog resumes the restore.
                restorePasswordError = null
                pendingRestorePayload = payload
            }
            else -> finishDriveRestore(payload)
        }
    }

    val driveSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        scope.launch {
            val action = pendingDriveAction
            pendingDriveAction = null
            val signedIn = driveSyncManager.handleSignInResult(result.data)
            when {
                !signedIn -> {
                    driveBusy = false
                    snackbarHostState.showSnackbar(driveSignInFailedMessage)
                }
                action == DriveAction.BACKUP -> {
                    // Sign-in done; the password still has to be collected
                    // before anything is encrypted or uploaded.
                    driveBusy = false
                    showBackupPasswordDialog = true
                }
                action == DriveAction.RESTORE -> runDriveRestore()
                else -> driveBusy = false
            }
        }
    }

    // Message templates are resolved in composition (so they follow the locale) and
    // formatted with the runtime counts inside the coroutine.
    val exportSuccessTemplate = stringResource(R.string.csv_export_success)
    val exportFailedMessage = stringResource(R.string.csv_export_failed)
    val importFailedMessage = stringResource(R.string.csv_import_failed)
    val importAllDuplicatesMessage = stringResource(R.string.csv_import_all_duplicates)
    val importPartialTemplate = stringResource(R.string.csv_import_partial)
    val importSuccessTemplate = stringResource(R.string.csv_import_success)
    // Resolved from the typed errors, not literals: these are the same strings the
    // rest of the app reports a failed read/write with.
    val loadFailedMessage = stringResource(UiError.LOAD_FAILED.messageRes)
    val saveFailedMessage = stringResource(UiError.SAVE_FAILED.messageRes)

    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // Written straight to the SAF uri. The previous version staged the file
                // in the public Downloads directory first, which cannot succeed on
                // API 30+ and threw out of this unguarded coroutine.
                //
                // The rows are read here, once, instead of being collected in
                // composition: an export is a one-shot, and observing the whole table
                // kept a full-table flow alive the entire time Settings was on screen
                // (ADR 0003 — aggregate, and bound what you load).
                val toExport = boundaryOrNull(TAG) { repository.getAllTransactions().first() }
                val rows = if (toExport == null) {
                    -1
                } else {
                    withContext(Dispatchers.IO) {
                        CsvManager.exportToCsv(context, toExport, uri)
                    }
                }
                val message = if (rows >= 0) {
                    String.format(exportSuccessTemplate, rows)
                } else {
                    exportFailedMessage
                }
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { CsvManager.importFromCsv(context, uri) }
                // Read once, inside the coroutine. Without it the duplicate filter
                // would see an empty history and import every row again.
                val existing = boundaryOrNull(TAG) { repository.getAllTransactions().first() }
                if (existing == null) {
                    snackbarHostState.showSnackbar(loadFailedMessage)
                    return@launch
                }
                // Re-importing the same file used to duplicate every row: the
                // duplicate detector was never consulted on this path.
                val fresh = result.imported.filter { incoming ->
                    DuplicateDetector.detectDuplicates(incoming, existing).isEmpty()
                }
                if (fresh.isNotEmpty()) {
                    // CSV rows carry no sourceSmsId, so the DAO's conflict strategy
                    // cannot protect them, and the loop writes row by row: an
                    // unguarded failure could crash with half the file written.
                    val written = boundary(TAG, false) {
                        repository.saveTransactions(fresh)
                        true
                    }
                    if (!written) {
                        snackbarHostState.showSnackbar(saveFailedMessage)
                        return@launch
                    }
                }
                val message = when {
                    result.imported.isEmpty() -> importFailedMessage
                    fresh.isEmpty() -> importAllDuplicatesMessage
                    result.skippedRows > 0 ->
                        String.format(importPartialTemplate, fresh.size, result.skippedRows)
                    else -> String.format(importSuccessTemplate, fresh.size)
                }
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    SettingsScreen(
        currentTheme = themeMode,
        onThemeChanged = onThemeChanged,
        dynamicColor = dynamicColor,
        onDynamicColorChanged = onDynamicColorChanged,
        currencyCode = currencyCode,
        onCurrencyChanged = onCurrencyChanged,
        snackbarHostState = snackbarHostState,
        onBack = { navController.popBackStack() },
        onExportCsv = { csvLauncher.launch("AuraSpend_export.csv") },
        onImportCsv = { importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values")) },
        onBackupToDrive = {
            if (!driveBusy) {
                if (driveSyncManager.isSignedIn()) {
                    showBackupPasswordDialog = true
                } else {
                    // Busy from the tap: the sign-in round trip must not be a
                    // window where a second tap queues another action.
                    driveBusy = true
                    pendingDriveAction = DriveAction.BACKUP
                    driveSignInLauncher.launch(driveSyncManager.getSignInIntent())
                }
            }
        },
        onRestoreFromDrive = {
            if (!driveBusy) {
                if (driveSyncManager.isSignedIn()) {
                    scope.launch { runDriveRestore() }
                } else {
                    driveBusy = true
                    pendingDriveAction = DriveAction.RESTORE
                    driveSignInLauncher.launch(driveSyncManager.getSignInIntent())
                }
            }
        },
        driveBusy = driveBusy,
        onManageCategories = { navController.navigate(Routes.CATEGORIES) },
        onManageSubscriptions = { navController.navigate(Routes.SUBSCRIPTIONS) },
        onManageBudgets = { navController.navigate(Routes.BUDGETS) },
        onOpenLicenses = { navController.navigate(Routes.LICENSES) },
        reviewQueueCount = reviewQueueCount,
        onOpenReviewQueue = { navController.navigate(Routes.UNRECOGNIZED_SMS) },
        aiModelState = aiModelState,
        onDownloadModel = {
            // Downloading from Settings is itself the consent.
            ModelDownloadManager.markConsentGiven(context)
            if (isNotificationPermissionNeeded(context)) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            ModelDownloadManager.start(context)
        },
        onCancelModelDownload = { ModelDownloadManager.cancel() },
        onDeleteModel = { ModelDownloadManager.deleteModel(context) },
        autoDetectEnabled = AutoDetect.isEnabled(context),
        onAutoDetectChanged = { enabled ->
            AutoDetect.setEnabled(context, enabled)
            if (enabled) {
                if (isNotificationPermissionNeeded(context)) {
                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                // Start draining now rather than at the next lifecycle transition: the user
                // just asked for categorisation, and the loop is what does it in the
                // foreground as well as the background.
                BackgroundClassificationCoordinator.start(context)
                scope.launch(Dispatchers.IO) { AutoClassificationWorker.runNow(context) }
            } else {
                // Stop everything this feature had running, and clear its notification: a
                // dismissed progress notification the user cannot explain is worse than none.
                BackgroundClassificationCoordinator.stop()
                (context.applicationContext as? AuraSpendApp)?.smsProgressNotifier?.cancel()
                scope.launch(Dispatchers.IO) { AutoClassificationWorker.cancelPendingWork(context) }
            }
        }
    )

    if (showBackupPasswordDialog) {
        BackupPasswordDialog(
            mode = BackupPasswordMode.CREATE,
            confirmLabel = stringResource(R.string.settings_drive_backup),
            busy = driveBusy,
            onConfirm = { password ->
                showBackupPasswordDialog = false
                scope.launch { runDriveBackup(password) }
            },
            onDismiss = { showBackupPasswordDialog = false }
        )
    }

    pendingRestorePayload?.let { payload ->
        BackupPasswordDialog(
            mode = BackupPasswordMode.UNLOCK,
            confirmLabel = stringResource(R.string.action_restore),
            busy = driveBusy,
            error = restorePasswordError,
            onConfirm = { password ->
                scope.launch {
                    // busy first: it disables the dialog's buttons, so a second
                    // tap cannot start a second PBKDF2 derivation.
                    driveBusy = true
                    // PBKDF2 at production iterations is ~1s of CPU; keep it off
                    // the main thread or the dialog janks while it verifies.
                    val decrypted = withContext(Dispatchers.IO) {
                        BackupCrypto.decrypt(payload, password)
                    }
                    if (decrypted == null) {
                        driveBusy = false
                        restorePasswordError = wrongPasswordMessage
                    } else {
                        pendingRestorePayload = null
                        restorePasswordError = null
                        finishDriveRestore(decrypted)
                    }
                }
            },
            onDismiss = {
                pendingRestorePayload = null
                restorePasswordError = null
            }
        )
    }
}

/** Which Drive action a sign-in round trip should continue with afterwards. */
private enum class DriveAction { BACKUP, RESTORE }
