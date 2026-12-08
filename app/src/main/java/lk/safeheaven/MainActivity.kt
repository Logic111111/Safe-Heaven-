package lk.safeheaven

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.CheckIn
import lk.safeheaven.sos.SosService
import lk.safeheaven.sos.Volunteer
import lk.safeheaven.trip.Notifications
import lk.safeheaven.ui.screens.CloudScreen
import lk.safeheaven.ui.screens.HelperScreen
import lk.safeheaven.ui.screens.CheckInScreen
import lk.safeheaven.ui.screens.FakeCallScreen
import lk.safeheaven.trip.TripService
import lk.safeheaven.ui.screens.AlertsScreen
import lk.safeheaven.ui.screens.HomeScreen
import lk.safeheaven.ui.screens.OnboardingScreen
import lk.safeheaven.ui.screens.SettingsScreen
import lk.safeheaven.ui.screens.SosActiveScreen
import lk.safeheaven.ui.screens.TaxiPhotoScreen
import lk.safeheaven.ui.screens.TripActiveScreen
import lk.safeheaven.ui.screens.TripSetupScreen
import lk.safeheaven.ui.screens.VaultScreen
import lk.safeheaven.ui.theme.SafeHeavenTheme
import lk.safeheaven.ui.theme.Sh

private enum class Screen { ONBOARDING, HOME, SOS, TRIP_SETUP, TRIP_ACTIVE, TAXI_PHOTO, VAULT, ALERTS, SETTINGS, CHECK_IN, FAKE_CALL, HELP, CLOUD }

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(lk.safeheaven.ui.Lang.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openHelp(intent)
        setContent { SafeHeavenTheme { Root() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openHelp(intent)
    }

    /** A volunteer tapped a nearby-SOS notification. */
    private fun openHelp(i: android.content.Intent?) {
        i?.getStringExtra(Notifications.EXTRA_HELP)?.let { Volunteer.focus.value = it }
    }
}

/** Where to land when the app opens: an active SOS or trip always comes back until she ends it. */
private fun startScreen(prefs: Prefs): Screen = when {
    !prefs.onboarded || prefs.realPin == null -> Screen.ONBOARDING
    prefs.sosAlertId != null && !prefs.sosHidden -> Screen.SOS
    prefs.checkInDue -> Screen.CHECK_IN
    prefs.activeTripJson != null -> Screen.TRIP_ACTIVE
    else -> Screen.HOME
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val sosVisible = SosService.status.collectAsState().value != null
    var screen by remember { mutableStateOf(startScreen(prefs)) }
    val onboarded = screen != Screen.ONBOARDING

    // Opening the app (re)arms the power-button guard and brings back a trip the system killed.
    LaunchedEffect(onboarded) {
        if (onboarded) {
            SosService.guard(ctx)
            TripService.resume(ctx)
        }
    }
    // An SOS fired from anywhere (power button, wristband) opens its screen.
    LaunchedEffect(sosVisible) { if (sosVisible && onboarded) screen = Screen.SOS }
    // A check-in timer that ran out asks "Are you safe?" right away.
    val checkInDue by CheckIn.due.collectAsState()
    LaunchedEffect(checkInDue) { if (checkInDue && onboarded && !sosVisible) screen = Screen.CHECK_IN }
    // A volunteer tapped a nearby-SOS notification (her own SOS screen always wins).
    val helpFor by Volunteer.focus.collectAsState()
    LaunchedEffect(helpFor) { if (helpFor != null && onboarded && !sosVisible) screen = Screen.HELP }
    BackHandler(enabled = screen != Screen.HOME && onboarded) { screen = Screen.HOME }

    Box(Modifier.fillMaxSize().background(Sh.background).statusBarsPadding().navigationBarsPadding()) {
        when (screen) {
            Screen.ONBOARDING -> OnboardingScreen(onDone = { screen = Screen.HOME })
            Screen.HOME -> HomeScreen(
                onStartTrip = { screen = Screen.TRIP_SETUP },
                onOpenTrip = { screen = Screen.TRIP_ACTIVE },
                onOpenSos = { screen = Screen.SOS },
                onTaxiPhoto = { screen = Screen.TAXI_PHOTO },
                onVault = { screen = Screen.VAULT },
                onAlerts = { screen = Screen.ALERTS },
                onSettings = { screen = Screen.SETTINGS },
                onCheckIn = { screen = Screen.CHECK_IN },
                onFakeCall = { screen = Screen.FAKE_CALL },
                onCloud = { screen = Screen.CLOUD },
            )
            Screen.SOS -> SosActiveScreen(onHome = { screen = Screen.HOME })
            Screen.TRIP_SETUP -> TripSetupScreen(onStarted = { screen = Screen.TRIP_ACTIVE }, onCancel = { screen = Screen.HOME })
            Screen.TRIP_ACTIVE -> TripActiveScreen(onClosed = { screen = Screen.HOME })
            Screen.TAXI_PHOTO -> TaxiPhotoScreen(onDone = { screen = Screen.HOME })
            Screen.VAULT -> VaultScreen(onBack = { screen = Screen.HOME })
            Screen.ALERTS -> AlertsScreen(onBack = { screen = Screen.HOME })
            Screen.CHECK_IN -> CheckInScreen(onBack = { screen = Screen.HOME })
            Screen.FAKE_CALL -> FakeCallScreen(onBack = { screen = Screen.HOME })
            Screen.HELP -> HelperScreen(onBack = { screen = Screen.HOME })
            Screen.CLOUD -> CloudScreen(onBack = { screen = Screen.HOME })
            Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.HOME }, onRedoSetup = { screen = Screen.ONBOARDING })
        }
    }
}
