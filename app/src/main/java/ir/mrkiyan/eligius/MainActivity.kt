package ir.mrkiyan.eligius

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LocaleHelper.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val s by SettingsStore.flow.collectAsStateWithLifecycle()
            val dark = isDark(s)
            DisposableEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(transparent, transparent) { dark },
                    navigationBarStyle = SystemBarStyle.auto(transparent, transparent) { dark }
                )
                onDispose { }
            }
            AppTheme(s, dark) { Root(onLanguageChanged = { recreate() }) }
        }
    }
}

@Composable
private fun Root(onLanguageChanged: () -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val auth by AuthStore.flow.collectAsStateWithLifecycle()
    val st by Engine.status.collectAsStateWithLifecycle()
    val paused by Engine.paused.collectAsStateWithLifecycle()
    val s by SettingsStore.flow.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableIntStateOf(if (AuthStore.isLoggedIn) HOME else AUTH) }
    val scope = rememberCoroutineScope()

    // Phase 3 license gate UI state (docs 06 §5.2 / §3.9).
    var licenseDialogVisible by rememberSaveable { mutableStateOf(false) }
    var licenseDialogError by rememberSaveable { mutableStateOf<String?>(null) }
    var licenseDialogActiveDevice by rememberSaveable { mutableStateOf<Long?>(null) }

    // Phase 5b trial banner: shown ONLY when the backend gate itself reported
    // NO_ACTIVE_LICENSE with trial_eligible=true (server gate = has_trial_ever)
    // — never from local cache emptiness, never for accounts whose
    // subscription lives on another device (those get DEVICE_LIMIT_REACHED →
    // transfer flow instead).
    var trialBannerVisible by rememberSaveable { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Log in / log out drives the gate: jump between the login screen and Home — only then,
    // and not on recreation, so manual navigation survives a rotation.
    var lastAuth by remember { mutableStateOf(auth) }
    LaunchedEffect(auth) {
        if (auth != lastAuth) {
            screen = if (auth != null) HOME else AUTH
            Engine.loadUsage(auth?.username)
            lastAuth = auth
        }
    }

    BackHandler(enabled = screen == AUTH) { }   // the gate: no backing out of the login screen
    BackHandler(enabled = screen == LOGS) { screen = HOME }
    BackHandler(enabled = screen == SPLIT) { screen = SETTINGS }
    BackHandler(enabled = screen == PLAN) { screen = HOME }
    // AUTH_WEB: AuthWebScreen registers its own handler (WebView history first).

    // The big connect button in the bottom bar: start / stop the tunnel, then land on Home.
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) TunnelService.start(ctx)
    }
    fun toggleConnect() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (st.phase == Phase.IDLE) {
            // LICENSE PRE-CHECK (Phase 3 — docs 06 §4.2): the VPN connect is
            // gated by auth + device binding + license + offline entitlement.
            // The gate result drives the UI dialog; the tunnel gate in
            // TunnelService is authoritative either way.
            scope.launch {
                val gate = LicenseStore.ensureValid()
                if (gate.isValid) {
                    val i = if (s.vpnMode) VpnService.prepare(ctx) else null
                    if (i != null) vpnLauncher.launch(i) else TunnelService.start(ctx)
                    screen = HOME
                    trialBannerVisible = false
                } else {
                    licenseDialogError = gate.error
                    licenseDialogActiveDevice = gate.activeDeviceId
                    screen = HOME
                    // P9.2.1 (owner flow directive): NO active subscription →
                    //   • trial unused  → the FREE-TRIAL modal comes first;
                    //   • trial used    → the PURCHASE modal.
                    // The two modals are mutually exclusive; dismissing the
                    // trial modal hands over to the purchase dialog.
                    if (gate.error == "NO_ACTIVE_LICENSE" && gate.trialEligible) {
                        trialBannerVisible = true
                        licenseDialogVisible = false
                    } else {
                        trialBannerVisible = false
                        licenseDialogVisible = true
                    }
                }
            }
        } else if (st.phase != Phase.STOPPING) {
            TunnelService.stop(ctx)
        }
    }

    val glow = LocalExtra.current.a
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Phase 5b trial grant MODAL (P9.2.1 owner request — was a banner) —
        // driven by the server-reported eligibility only; on success the
        // license is re-fetched from the backend (ensureValid).
        if (screen == HOME && trialBannerVisible) {
            TrialGrantBanner(
                onTrialGranted = {
                    scope.launch {
                        val g = LicenseStore.ensureValid()
                        trialBannerVisible = !g.isValid
                    }
                },
                onDismiss = {
                    // Owner flow: «بعداً» → hand over to the PURCHASE modal
                    // (licenseDialogError already holds NO_ACTIVE_LICENSE).
                    trialBannerVisible = false
                    licenseDialogVisible = true
                }
            )
        }
        Box(Modifier.weight(1f)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(glow.copy(alpha = 0.10f), Color.Transparent), endY = 900f)
                    )
                ) {
                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = { fadeIn(tween(280)) togetherWith fadeOut(tween(200)) },
                        label = "nav"
                    ) { sc ->
                        when (sc) {
                            HOME -> HomeScreen(openLogs = { screen = LOGS })
                            CONNECTION -> ConnectionScreen(back = { screen = HOME })
                            SETTINGS -> SettingsScreen(
                                back = { screen = HOME }, openLogs = { screen = LOGS },
                                openSplit = { screen = SPLIT }, onLanguageChanged = onLanguageChanged
                            )
                            ACCOUNT -> AccountScreen(back = { screen = HOME })
                            LOGS -> LogsScreen(back = { screen = HOME })
                            SPLIT -> SplitScreen(back = { screen = SETTINGS })
                            AUTH -> AuthScreen(onRegister = { screen = AUTH_REGISTER }, onForgot = { screen = AUTH_FORGOT })
                            // SECURITY FIX: "Log in" from the register screen opens the LOGIN screen,
                            // never the app itself.
                            AUTH_REGISTER -> AuthRegisterScreen(onBack = { screen = AUTH }, onLogin = { screen = AUTH })
                            AUTH_FORGOT -> AuthForgotScreen(onBack = { screen = AUTH })
                            AUTH_WEB -> AuthWebScreen(onBack = { screen = AUTH })
                            PLAN -> PlanSelectionScreen(onBack = { screen = HOME })
                        }
                    }
                }
            }
        }
        // Phase 3: license gate dialog (invalid/expired/revoked/limit reached).
        if (licenseDialogVisible) {
            LicenseStatusDialog(
                error = licenseDialogError,
                activeDeviceId = licenseDialogActiveDevice,
                onChoosePlan = {
                    licenseDialogVisible = false
                    screen = PLAN
                },
                onDismiss = {
                    licenseDialogVisible = false
                    licenseDialogError = null
                    licenseDialogActiveDevice = null
                }
            )
        }
        if (screen == HOME || screen == CONNECTION || screen == SETTINGS || screen == ACCOUNT) {
            BottomBar(
                connectionSelected = screen == CONNECTION,
                settingsSelected = screen == SETTINGS,
                accountSelected = screen == ACCOUNT,
                logsSelected = screen == LOGS,
                phase = st.phase,
                onConnection = { screen = CONNECTION },
                onSettings = { screen = SETTINGS },
                onAccount = { screen = ACCOUNT },
                onLogs = { screen = LOGS },
                onConnect = { toggleConnect() }
            )
        }
    }
}

private const val HOME = 0
private const val CONNECTION = 1
private const val SETTINGS = 2
private const val ACCOUNT = 3
private const val LOGS = 4
private const val SPLIT = 5
private const val AUTH = 6
private const val AUTH_WEB = 7
private const val AUTH_REGISTER = 8
private const val AUTH_FORGOT = 9
private const val PLAN = 10
