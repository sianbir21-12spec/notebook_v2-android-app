package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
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
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.CampusConnectTheme
import com.example.ui.theme.CampusThemeMode
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ROUTE_CHAT = "chat"
private const val ROUTE_ARCADE = "arcade"
private const val ROUTE_ADMIN = "admin"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        lifecycleScope.launch(Dispatchers.IO) {
            NotificationHelper.ensureChannel(applicationContext)
        }

        setContent {
            val context = LocalContext.current
            val prefsRepo = remember(context) { PreferencesRepository(context) }
            val themeMode by prefsRepo.themeModeFlow.collectAsStateWithLifecycle(initialValue = CampusThemeMode.MIDNIGHT)

            CampusConnectTheme(themeMode = themeMode) {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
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
            AuthenticatedCampusApp(currentUserId = uid)
        }
    }
}

@Composable
private fun AuthenticatedCampusApp(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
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

    val isSyncing by viewModel.isSyncingUser.collectAsStateWithLifecycle()
    val currentUserProfile by viewModel.currentUserProfile.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val notificationPrefs by viewModel.notificationPrefs.collectAsStateWithLifecycle()

    var showProfileDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    if (isSyncing && currentUserProfile == null) {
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
            onDismiss = { showProfileDialog = false },
            onSave = viewModel::updateMyProfile,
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
            notificationPrefs = notificationPrefs,
            onSelectTheme = viewModel::setThemeMode,
            onUpdateNotificationPrefs = viewModel::setNotificationPrefs,
            onDismiss = { showSettingsDialog = false }
        )
    }
}
