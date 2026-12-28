package com.example

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.DevicePrefs
import com.example.data.local.SafeNestDatabase
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.remote.SafeNestRepository
import com.example.device.DevicePolicyHelper
import com.example.device.NetworkMonitor
import com.example.service.SupervisionService
import com.example.ui.admin.DeveloperAdminScreen
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutSafely
import com.example.ui.child.ChildHomeScreen
import com.example.ui.child.ChildViewModel
import com.example.ui.components.ParentPinDialog
import com.example.ui.i18n.AppStrings
import com.example.ui.onboarding.RoleSelectionScreen
import com.example.ui.parent.ParentHomeScreen
import com.example.ui.parent.ParentViewModel
import com.example.ui.theme.SafeNestTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wakeScreenIfNeeded()
        enableEdgeToEdge()
        setContent {
            SafeNestTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    SafeNestApp()
                }
            }
        }
    }

    private fun wakeScreenIfNeeded() {
        if (!DevicePolicyHelper.isEmulator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(KeyguardManager::class.java)
            if (km?.isKeyguardLocked == true) {
                runCatching { km.requestDismissKeyguard(this, null) }
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun SafeNestApp() {
    val context = LocalContext.current
    val isFirebaseInitialized = remember(context) {
        FirebaseApp.getApps(context).isNotEmpty()
    }
    if (!isFirebaseInitialized) {
        FirebaseConfigMissingScreen()
        return
    }

    val auth = remember { Firebase.auth }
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
        key(user.uid) {
            AuthenticatedHost(
                userId = user.uid,
                displayName = user.displayName ?: user.email?.substringBefore("@") ?: "Family Member",
            )
        }
    }
}

@Composable
private fun FirebaseConfigMissingScreen() {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp)
            .testTag("missing_firebase_config_screen"),
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudOff,
                    contentDescription = "Firebase setup needed",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "Firebase Config Missing",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "This APK was built without google-services.json, so Google Sign-In and Parent/Child cloud sync are not connected yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "To fix: open your GitHub repo → Settings → Secrets and variables → Actions → New repository secret, name it GOOGLE_SERVICES_JSON, paste your Firebase google-services.json content, add the workflow SHA-1 in Firebase Console, and re-run Build SafeNest APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedHost(
    userId: String,
    displayName: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { DevicePrefs(context.applicationContext) }
    val repository = remember(context) {
        val db = FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))
        SafeNestRepository(db)
    }

    val localSession by prefs.sessionFlow.collectAsStateWithLifecycle(initialValue = null)
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var profileLoaded by remember { mutableStateOf(false) }
    var isSavingRole by remember { mutableStateOf(false) }
    var roleError by remember { mutableStateOf<String?>(null) }
    var forceRolePicker by remember { mutableStateOf(false) }
    var showDeveloperAdmin by remember { mutableStateOf(false) }
    var showPinGate by remember { mutableStateOf(false) }
    var pinGateAction by remember { mutableStateOf<String?>(null) }
    var pinGateError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(userId) {
        repository.observeUserProfile(userId)
            .catch { error ->
                val fs = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fs == null && error is CancellationException) throw error
                profileLoaded = true
            }
            .collect { remote ->
                profile = remote
                profileLoaded = true
                val remoteRole = UserRole.safeParse(remote?.role)
                if (remoteRole != null && localSession?.role == null) {
                    prefs.saveRole(remoteRole)
                }
            }
    }

    val activeRole = if (forceRolePicker) {
        null
    } else {
        localSession?.role ?: UserRole.safeParse(profile?.role)
    }

    val doSignOut: () -> Unit = {
        SupervisionService.stop(context)
        signOutSafely(context, scope)
    }

    when {
        showDeveloperAdmin -> {
            DeveloperAdminScreen(onBack = { showDeveloperAdmin = false })
        }

        localSession == null || (!profileLoaded && activeRole == null) -> {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize(),
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Opening SafeNest…")
            }
        }

        activeRole == null -> {
            RoleSelectionScreen(
                displayName = displayName,
                isSaving = isSavingRole,
                errorMessage = roleError,
                onSelectRole = { role ->
                    scope.launch {
                        isSavingRole = true
                        roleError = null
                        prefs.saveRole(role)
                        val roleFamilyId = if (role == UserRole.CHILD) {
                            localSession?.familyId
                        } else {
                            profile?.familyId
                        }
                        val res = repository.saveUserRole(role, displayName, familyId = roleFamilyId)
                        isSavingRole = false
                        if (res.isSuccess) {
                            forceRolePicker = false
                        } else {
                            // Keep local role so user can proceed offline; surface message only if needed
                            forceRolePicker = false
                        }
                    }
                },
                onSignOut = doSignOut,
            )
        }

        activeRole == UserRole.PARENT -> {
            val parentVm: ParentViewModel = viewModel(
                key = "parent_$userId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                        ParentViewModel(
                            repository = SafeNestRepository(db),
                            currentUserId = userId,
                            displayName = displayName,
                            appContext = app,
                        )
                    }
                },
            )
            ParentHomeScreen(
                viewModel = parentVm,
                languageCode = localSession?.languageCode ?: "en",
                hasParentPin = localSession?.hasParentPin ?: false,
                onLanguageChange = { code -> scope.launch { prefs.setLanguageCode(code) } },
                onSetPin = { pin -> scope.launch { prefs.setParentPin(pin) } },
                onOpenDeveloperAdmin = { showDeveloperAdmin = true },
                onSwitchRole = { forceRolePicker = true },
                onSignOut = doSignOut,
            )
        }

        activeRole == UserRole.CHILD -> {
            val childVm: ChildViewModel = viewModel(
                key = "child_$userId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                        val dao = SafeNestDatabase.getInstance(app).supervisionDao()
                        ChildViewModel(
                            appContext = app,
                            repository = SafeNestRepository(db),
                            dao = dao,
                            prefs = DevicePrefs(app),
                            networkMonitor = NetworkMonitor(app),
                            currentUserId = userId,
                            displayName = displayName,
                            initialFamilyId = profile?.familyId,
                            initialParentUid = localSession?.parentUid,
                        )
                    }
                },
            )
            ChildHomeScreen(
                viewModel = childVm,
                languageCode = localSession?.languageCode ?: "en",
                hasParentPin = localSession?.hasParentPin ?: false,
                onOpenDeveloperAdmin = { showDeveloperAdmin = true },
                onVerifyParentPin = { entered -> prefs.verifyParentPin(entered) },
                onSwitchRole = {
                    if (localSession?.hasParentPin == true) {
                        pinGateError = null
                        pinGateAction = "SWITCH_ROLE"
                        showPinGate = true
                    } else {
                        forceRolePicker = true
                    }
                },
                onSignOut = {
                    if (localSession?.hasParentPin == true) {
                        pinGateError = null
                        pinGateAction = "SIGN_OUT"
                        showPinGate = true
                    } else {
                        doSignOut()
                    }
                },
            )
        }
    }

    if (showPinGate) {
        val strings = AppStrings.forCode(localSession?.languageCode ?: "en")
        ParentPinDialog(
            title = strings.parentPinTitle,
            prompt = strings.enterPinPrompt,
            confirmLabel = strings.confirm,
            cancelLabel = strings.cancel,
            errorText = pinGateError,
            onDismiss = {
                showPinGate = false
                pinGateAction = null
                pinGateError = null
            },
            onSubmit = { entered ->
                scope.launch {
                    val ok = prefs.verifyParentPin(entered)
                    if (ok) {
                        val action = pinGateAction
                        showPinGate = false
                        pinGateAction = null
                        pinGateError = null
                        if (action == "SIGN_OUT") doSignOut()
                        else forceRolePicker = true
                    } else {
                        pinGateError = strings.wrongPinError
                    }
                }
            },
        )
    }
}
