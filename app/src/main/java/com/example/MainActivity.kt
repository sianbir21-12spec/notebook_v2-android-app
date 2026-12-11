package com.example

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.AdminRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.signOutCampusUser
import com.example.ui.admin.AdminConsoleScreen
import com.example.ui.arcade.ArcadeScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.chat.ChatScreen
import com.example.ui.chat.ChatViewModel
import com.example.ui.profile.ProfileDialog
import com.example.ui.security.AppLockScreen
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusConnectTheme
import com.example.ui.theme.CampusThemeMode
import com.example.ui.theme.resolveIsDark
import com.example.util.NotificationHelper
import com.example.worker.NotificationSyncWorker
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ROUTE_CHAT = "chat"
private const val ROUTE_ARCADE = "arcade"
private const val ROUTE_ADMIN = "admin"

class MainActivity : FragmentActivity() {

    private var pendingDeepLink by mutableStateOf<Pair<String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractDeepLink(intent)
        lifecycleScope.launch(Dispatchers.IO) {
            NotificationHelper.ensureChannels(applicationContext)
            NotificationSyncWorker.schedulePeriodicSync(applicationContext)
        }

        setContent {
            val context = LocalContext.current
            val prefsRepo = remember(context) { PreferencesRepository(context) }
            val themeMode by prefsRepo.themeModeFlow.collectAsStateWithLifecycle(initialValue = CampusThemeMode.MIDNIGHT)
            val brightnessMode by prefsRepo.brightnessModeFlow.collectAsStateWithLifecycle(initialValue = CampusBrightnessMode.DARK)
            val isDark = resolveIsDark(brightnessMode)

            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            CampusConnectTheme(themeMode = themeMode, brightnessMode = brightnessMode) {
                AppContent(
                    pendingDeepLink = pendingDeepLink,
                    onConsumeDeepLink = { pendingDeepLink = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractDeepLink(intent)
    }

    private fun extractDeepLink(intent: Intent?) {
        val type = intent?.getStringExtra(NotificationHelper.EXTRA_DEEP_LINK_TYPE)
        val roomId = intent?.getStringExtra(NotificationHelper.EXTRA_DEEP_LINK_ROOM_ID)
        if (!type.isNullOrBlank()) {
            pendingDeepLink = type to (roomId ?: "general")
        }
    }
}

@Composable
fun AppContent(
    pendingDeepLink: Pair<String, String>?,
    onConsumeDeepLink: () -> Unit
) {
    val auth: FirebaseAuth = remember { Firebase.auth }
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = auth.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedCampusApp(
                currentUserId = uid,
                pendingDeepLink = pendingDeepLink,
                onConsumeDeepLink = onConsumeDeepLink
            )
        }
    }
}

@Composable
private fun AuthenticatedCampusApp(
    currentUserId: String,
    pendingDeepLink: Pair<String, String>?,
    onConsumeDeepLink: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefsRepo = remember(context) { PreferencesRepository(context.applicationContext) }
    val navController = rememberNavController()

    val viewModel: ChatViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ChatViewModel(
                    chatRepo = ChatRepository(db),
                    adminRepo = AdminRepository(db),
                    prefsRepo = PreferencesRepository(app),
                    appContext = app.applicationContext,
                    currentUserId = currentUserId
                )
            }
        }
    )

    // Attach app-level ProcessLifecycleOwner observer for reliable Away detection
    DisposableEffect(viewModel) {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        lifecycle.addObserver(viewModel.presenceTracker)
        onDispose { lifecycle.removeObserver(viewModel.presenceTracker) }
    }

    val isSyncing by viewModel.isSyncingUser.collectAsStateWithLifecycle()
    val syncError by viewModel.syncError.collectAsStateWithLifecycle()
    val currentUserProfile by viewModel.currentUserProfile.collectAsStateWithLifecycle()
    val privateInfo by viewModel.privateInfo.collectAsStateWithLifecycle()
    val privacyPrefs by viewModel.privacyPreferences.collectAsStateWithLifecycle()
    val sessions by viewModel.userSessions.collectAsStateWithLifecycle()
    val currentSessionId by viewModel.currentSessionId.collectAsStateWithLifecycle()
    val sessionRevoked by viewModel.sessionRevoked.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val brightnessMode by viewModel.brightnessMode.collectAsStateWithLifecycle()
    val notificationPrefs by viewModel.notificationPrefs.collectAsStateWithLifecycle()
    val appLockState by viewModel.appLockState.collectAsStateWithLifecycle()

    var isAppUnlocked by remember(currentUserId) { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(sessionRevoked) {
        if (sessionRevoked) {
            signOutCampusUser(
                credentialManager = credentialManager,
                scope = scope,
                beforeSignOut = { viewModel.prepareForSignOut() }
            )
        }
    }

    LaunchedEffect(pendingDeepLink, currentUserProfile) {
        if (pendingDeepLink != null && currentUserProfile != null) {
            val (type, roomId) = pendingDeepLink
            if (type == "arcade") {
                navController.navigate(ROUTE_ARCADE) { launchSingleTop = true }
            } else if (type == "security") {
                showProfileDialog = true
            } else {
                viewModel.handleDeepLink(type, roomId)
            }
            onConsumeDeepLink()
        }
    }

    if (appLockState.enabled && !isAppUnlocked) {
        AppLockScreen(
            appLockState = appLockState,
            onVerifyPin = { candidate -> prefsRepo.verifyAndRecordAttempt(candidate) },
            onUnlocked = { isAppUnlocked = true },
            onSignOutRequested = {
                signOutCampusUser(
                    credentialManager = credentialManager,
                    scope = scope,
                    beforeSignOut = { viewModel.prepareForSignOut() }
                )
            }
        )
        return
    }

    if (currentUserProfile == null && isSyncing) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
        return
    }

    if (currentUserProfile == null && !syncError.isNullOrBlank()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Could not connect to CampusConnect",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = syncError ?: "Profile sync failed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.syncSignedInUser() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Retry")
                    }
                    OutlinedButton(
                        onClick = {
                            signOutCampusUser(
                                credentialManager = credentialManager,
                                scope = scope,
                                beforeSignOut = { viewModel.prepareForSignOut() }
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sign Out")
                    }
                }
            }
        }
        return
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_CHAT
    ) {
        composable(ROUTE_CHAT) {
            ChatScreen(
                viewModel = viewModel,
                onOpenArcade = { navController.navigate(ROUTE_ARCADE) { launchSingleTop = true } },
                onOpenAdmin = { navController.navigate(ROUTE_ADMIN) { launchSingleTop = true } },
                onOpenProfile = { showProfileDialog = true },
                onOpenSettings = { showSettingsDialog = true }
            )
        }

        composable(ROUTE_ARCADE) {
            ArcadeScreen(
                viewModel = viewModel,
                onBackToChat = { navController.popBackStack() }
            )
        }

        composable(ROUTE_ADMIN) {
            AdminConsoleScreen(
                viewModel = viewModel,
                onBackToChat = { navController.popBackStack() }
            )
        }
    }

    val profile = currentUserProfile
    if (showProfileDialog && profile != null) {
        ProfileDialog(
            profile = profile,
            privateInfo = privateInfo,
            privacyPreferences = privacyPrefs,
            sessions = sessions,
            currentSessionId = currentSessionId,
            onDismiss = { showProfileDialog = false },
            onSave = viewModel::updateMyFullProfile,
            onPhoneLinked = viewModel::onPhoneNumberLinked,
            onRevokeSession = viewModel::revokeSession,
            onRevokeAllOtherSessions = viewModel::revokeAllOtherSessions,
            onSignOut = {
                showProfileDialog = false
                signOutCampusUser(
                    credentialManager = credentialManager,
                    scope = scope,
                    beforeSignOut = { viewModel.prepareForSignOut() }
                )
            }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            currentTheme = themeMode,
            currentBrightness = brightnessMode,
            notificationPrefs = notificationPrefs,
            appLockState = appLockState,
            onSelectTheme = viewModel::setThemeMode,
            onSelectBrightness = viewModel::setBrightnessMode,
            onUpdateNotificationPrefs = viewModel::setNotificationPrefs,
            onConfigureAppLock = viewModel::configureAppLockPin,
            onDisableAppLock = viewModel::disableAppLock,
            onDismiss = { showSettingsDialog = false }
        )
    }
}
