package com.meeqat.prayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.meeqat.prayer.data.AppSettings
import com.meeqat.prayer.ui.theme.MeeqatTheme
import com.meeqat.prayer.ui.theme.isDarkTheme

object Routes {
    const val HOME = "home"
    const val LOCATION = "location"
    const val SETTINGS = "settings"
    const val NOTIFICATIONS = "notifications"
    /** The qibla tab: the bearing to the Kaaba and the compass. */
    const val QIBLA = "qibla"
    /** The slim screen: the permission state only. */
    const val PERMISSIONS = "permissions"
    const val IQAMA_SOUND = "iqama_sound"
    const val FAJR = "fajr"
    const val ABOUT = "about"
    const val LIBRARY = "library/{target}"
    const val IQAMA_LIBRARY = "iqamalib/{target}"
    fun iqamaLibrary(target: String) = "iqamalib/$target"
    fun library(target: String?) = "library/${target ?: "general"}"
}

@Composable
fun MeeqatApp(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    MeeqatAppContent(vm, settings)
}

@Composable
fun MeeqatAppContent(vm: MainViewModel, settings: AppSettings?) {
    val s = settings ?: AppSettings()
    MeeqatTheme(s.theme) {
        // Both bars are transparent, so their icons have to follow the app's own theme: white icons over the ivory
        // background would be invisible, and the phone's mode is not the one the screens are drawn in.
        val dark = isDarkTheme(s.theme)
        val view = LocalView.current
        SideEffect {
            runCatching {
                val window = view.context.activityOrNull()?.window ?: return@runCatching
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (settings == null) {
                Box(Modifier.fillMaxSize())
            } else if (s.locationMode == com.meeqat.prayer.data.LocationMode.DEFAULT) {
                // Mandatory first-launch step: auto-location or a manual city pick before
                // anything else. There is no later/skip and no silent Cairo default.
                LocationGate(vm, s)
            } else {
                // The permission page is a top-level screen, not an overlay. While it is up the home content is not
                // composed at all: before this the page was drawn before the NavHost in the same Surface, so it sat
                // behind the home screen and showed through the gaps between cards. The location step above still
                // comes first, so the order is fixed: location, then this page, then home.
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val permStep = androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf<com.meeqat.prayer.notify.PermissionStep?>(null)
                }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    if (!permsCountedThisProcess) {
                        permsCountedThisProcess = true
                        com.meeqat.prayer.notify.PermissionChain.countOpen(ctx)
                    }
                    permStep.value = com.meeqat.prayer.notify.PermissionChain.nextDue(ctx)
                }
                if (permStep.value != null) {
                    PermissionPage(onFinished = { permStep.value = null })
                } else {
                val nav = rememberNavController()
                // The four tabs sit in a bar at the foot of the shell, exactly as the shipped build has them, and the
                // bar is only there on the tabs themselves: the inner screens keep their own back arrow.
                val navEntry by nav.currentBackStackEntryAsState()
                val currentRoute = navEntry?.destination?.route
                MeeqatShell(
                    currentRoute = currentRoute,
                    onSelect = { route ->
                        if (route != currentRoute) {
                            nav.navigate(route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                ) {
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) {
                        HomeScreen(s,
                            onLocation = { nav.navigate(Routes.LOCATION) },
                            onSettings = { nav.navigate(Routes.SETTINGS) },
                            onNotifications = { nav.navigate(Routes.NOTIFICATIONS) },
                            onFajr = { nav.navigate(Routes.FAJR) },
                            onHijriOffset = { d -> vm.update { it.copy(hijriOffsetDays = d) } })
                    }
                    composable(Routes.QIBLA) { QiblaScreen(s) }
                    composable(Routes.LOCATION) { LocationScreen(vm, s) { nav.popBackStack() } }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(vm, s, onBack = { nav.popBackStack() },
                            onLocation = { nav.navigate(Routes.LOCATION) },
                            onPermissions = { nav.navigate(Routes.PERMISSIONS) },
                            onAlerts = { nav.navigate(Routes.NOTIFICATIONS) },
                            onLibrary = { nav.navigate(Routes.library(null)) },
                            onFajr = { nav.navigate(Routes.FAJR) },
                            onAbout = { nav.navigate(Routes.ABOUT) })
                    }
                    composable(Routes.PERMISSIONS) { PermissionsScreen(vm, s) { nav.popBackStack() } }
                    composable(Routes.NOTIFICATIONS) {
                        NotificationsScreen(vm, s, onBack = { nav.popBackStack() }, onLibrary = { p -> nav.navigate(Routes.library(p.name)) },
                            onIqamaSound = { nav.navigate(Routes.IQAMA_SOUND) },
                            onGeneralLibrary = { nav.navigate(Routes.library(null)) })
                    }
                    composable(Routes.IQAMA_SOUND) {
                        IqamaSoundScreen(vm, s, onBack = { nav.popBackStack() },
                            onLibrary = { p -> nav.navigate(Routes.iqamaLibrary(p?.name ?: "general")) })
                    }
                    composable(Routes.LIBRARY) { entry ->
                        val t = entry.arguments?.getString("target")?.let { n -> com.meeqat.prayer.domain.Prayer.entries.firstOrNull { it.name == n } }
                        LibraryScreen(vm, s, t) { nav.popBackStack() }
                    }
                    composable(Routes.IQAMA_LIBRARY) { entry ->
                        val t = entry.arguments?.getString("target")?.let { n -> com.meeqat.prayer.domain.Prayer.entries.firstOrNull { it.name == n } }
                        LibraryScreen(vm, s, t, com.meeqat.prayer.data.SoundKind.IQAMA) { nav.popBackStack() }
                    }
                    composable(Routes.FAJR) { FajrInfoScreen(s) { nav.popBackStack() } }
                    composable(Routes.ABOUT) { AboutScreen { nav.popBackStack() } }
                }
                }
                }
            }
        }
    }
}

/**
 * The frame every tab screen lives in: the content on top, the four-tab bar at its foot, and the phone's system bars
 * kept clear. MainActivity calls enableEdgeToEdge, which hands the whole window to the app, so without this the status
 * bar sat on the first line of the page and the back/home buttons sat on the bar. The insets are a parameter so a test
 * can hand in a phone with on-screen buttons and drive the same code path the device drives.
 *
 * Nothing here assumes a width: the content takes whatever is left and scrolls inside its own screen, and the bar is at
 * least 72dp tall and grows with the text.
 */
@Composable
fun MeeqatShell(
    currentRoute: String?,
    onSelect: (String) -> Unit,
    insets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable () -> Unit
) {
    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(insets)
            .testTag("app_shell")
    ) {
        Box(Modifier.weight(1f).fillMaxWidth().testTag("shell_content")) { content() }
        if (BarItems.any { it.route == currentRoute }) {
            HomeBottomBar(currentRoute, onSelect = onSelect)
        }
    }
}

/**
 * Counted once per process, before the permission page decides which permissions are still owed. Counted by app
 * opens, not dates; nothing is asked once every permission is granted or put off.
 */
private var permsCountedThisProcess = false

/**
 * Mandatory first-launch location step (user spec): the app must know where the user is before it
 * shows anything else. Two choices only — auto-location (GPS permission) or a manual city pick —
 * no «Later» and no silent default to Cairo. The gate clears the moment the choice lands in
 * settings: GPS mode from refreshGps or MANUAL from chooseManual.
 */
@Composable
private fun LocationGate(vm: MainViewModel, s: AppSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val showManual = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showManual.value) {
        LocationScreen(vm, s) { showManual.value = false }
        return
    }
    fun hasPermission() =
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    // The choice is always shown, whether or not the permission is already granted, and nothing is detected until
    // he picks «تحديد موقعي تلقائيًا». When that pick has to pass through the permission dialog, the intent is kept
    // and the fix starts the moment the screen is in front again: no second tap, and no request made while the
    // dialog still owns the foreground.
    val busy by vm.gpsBusy.collectAsState()
    val pendingAuto = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val lifeOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    fun startAutoFix() { if (!busy) vm.refreshGps(true) }
    androidx.compose.runtime.DisposableEffect(lifeOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && pendingAuto.value) {
                pendingAuto.value = false
                startAutoFix()
            }
        }
        lifeOwner.lifecycle.addObserver(observer)
        onDispose { lifeOwner.lifecycle.removeObserver(observer) }
    }
    androidx.compose.runtime.LaunchedEffect(pendingAuto.value) {
        if (pendingAuto.value && lifeOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            pendingAuto.value = false
            startAutoFix()
        }
    }
    // Same deadline on the first screen: the waiting state ends here too, never by itself for ever.
    androidx.compose.runtime.LaunchedEffect(busy) {
        if (busy) {
            kotlinx.coroutines.delay(com.meeqat.prayer.data.GpsLocator.TOTAL_BUDGET_MS)
            if (busy) vm.abortGps()
        }
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { r ->
        if (r.values.any { it }) {
            // Start it here and now: waiting for the resume event alone left the tap dead on phones where the
            // dialog closes without a resume reaching this screen, and the busy guard keeps the two paths from
            // starting two requests.
            pendingAuto.value = false
            startAutoFix()
        } else {
            vm.message.value = "لم يُمنح إذن الموقع. يمكنك اختيار مدينتك يدويًا."
        }
    }
    // Every outcome of the attempt has to be visible on this first screen: without a host the message went nowhere
    // and a failed attempt looked exactly like a tap that did nothing.
    val gateMsg by vm.message.collectAsState()
    val gateSnack = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(gateMsg) {
        gateMsg?.let { gateSnack.showSnackbar(it); vm.message.value = null }
    }
    // A phone with its own location switch off can never produce a fix; say so before he taps, and give him the switch.
    var locationOff by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(!com.meeqat.prayer.data.GpsLocator(ctx).isLocationEnabled()) }
    androidx.compose.runtime.DisposableEffect(lifeOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                locationOff = !com.meeqat.prayer.data.GpsLocator(ctx).isLocationEnabled()
            }
        }
        lifeOwner.lifecycle.addObserver(obs)
        onDispose { lifeOwner.lifecycle.removeObserver(obs) }
    }
    androidx.compose.material3.Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(gateSnack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { gatePad ->
    Box(Modifier.fillMaxSize().padding(gatePad), contentAlignment = androidx.compose.ui.Alignment.Center) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            androidx.compose.material3.Text(
                "موقعك",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.Text(
                "يحتاج ميقات معرفة موقعك ليحسب مواقيت الصلاة بدقة. حدّد موقعك تلقائيًا، أو اختر مدينتك يدويًا.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            androidx.compose.material3.Button(
                enabled = !busy,
                onClick = {
                    if (hasPermission()) startAutoFix()
                    else permLauncher.launch(arrayOf(
                        android.Manifest.permission.ACCESS_COARSE_LOCATION,
                        android.Manifest.permission.ACCESS_FINE_LOCATION
                    ))
                }
            ) { androidx.compose.material3.Text("تحديد موقعي تلقائيًا") }
            if (busy) {
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.CircularProgressIndicator()
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.Text(
                    "جارٍ تحديد موقعك…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (locationOff) {
                Spacer(Modifier.height(14.dp))
                androidx.compose.material3.Text(
                    "خدمة الموقع (GPS) مغلقة على هذا الهاتف. شغّلها ثم أعد المحاولة، أو اختر مدينتك يدويًا.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                androidx.compose.material3.TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { androidx.compose.material3.Text("تشغيل خدمة الموقع") }
            }
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.TextButton(onClick = { showManual.value = true }) {
                androidx.compose.material3.Text("اختيار مدينة يدويًا")
            }
        }
    }
    }
}

/** The activity behind a Compose view's context, which is sometimes wrapped more than once. */
private tailrec fun android.content.Context.activityOrNull(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.activityOrNull()
    else -> null
}
