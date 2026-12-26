package com.example.moonvm.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.moonvm.auth.signOut
import com.example.moonvm.model.UiState
import com.example.moonvm.ui.screens.AutoSetupScreen
import com.example.moonvm.ui.screens.AutomationCenterScreen
import com.example.moonvm.ui.screens.DashboardScreen
import com.example.moonvm.ui.screens.DeployScreen
import com.example.moonvm.ui.screens.DiagnosticsScreen
import com.example.moonvm.ui.screens.ErrorCenterScreen
import com.example.moonvm.ui.screens.FileManagerScreen
import com.example.moonvm.ui.screens.IsoLibraryScreen
import com.example.moonvm.ui.screens.NetworkScreen
import com.example.moonvm.ui.screens.OsLibraryScreen
import com.example.moonvm.ui.screens.RemoteDesktopScreen
import com.example.moonvm.ui.screens.SettingsScreen
import com.example.moonvm.ui.screens.SetupWizardScreen
import com.example.moonvm.ui.screens.SnapshotsScreen
import com.example.moonvm.ui.screens.SshTerminalScreen
import com.example.moonvm.ui.screens.StorageScreen
import com.example.moonvm.ui.screens.SystemLogsScreen
import com.example.moonvm.ui.screens.VmDetailsScreen
import com.example.moonvm.ui.screens.VmManagerScreen
import com.example.moonvm.ui.screens.WelcomeInitScreen
import com.example.moonvm.viewmodel.MoonVmViewModel
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

data class NavDest(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val primary: Boolean = false
)

val MOONVM_DESTINATIONS = listOf(
    NavDest("dashboard", "Dashboard", Icons.Outlined.Dashboard, primary = true),
    NavDest("auto_setup", "Auto Setup", Icons.Outlined.AutoFixHigh),
    NavDest("vms", "Virtual Machines", Icons.Outlined.Computer, primary = true),
    NavDest("deploy", "Web Deploy", Icons.Outlined.RocketLaunch),
    NavDest("os_library", "OS Library", Icons.Outlined.CloudDownload),
    NavDest("desktop", "Remote Display", Icons.Outlined.DesktopWindows, primary = true),
    NavDest("ssh", "SSH Terminal", Icons.Outlined.Terminal, primary = true),
    NavDest("files", "Files", Icons.Outlined.Folder, primary = true),
    NavDest("storage", "Storage", Icons.Outlined.Storage),
    NavDest("iso", "ISO Images", Icons.Outlined.Album),
    NavDest("snapshots", "Snapshots", Icons.Outlined.PhotoCamera),
    NavDest("network", "Network", Icons.Outlined.Lan),
    NavDest("automation", "Automation", Icons.Outlined.AutoMode),
    NavDest("diagnostics", "Diagnostics", Icons.Outlined.HealthAndSafety),
    NavDest("errors", "Error Center", Icons.Outlined.ErrorOutline),
    NavDest("settings", "Settings", Icons.Outlined.Settings),
    NavDest("logs", "System Logs", Icons.Outlined.Article)
)

@Composable
fun MoonVmWorkstation(
    viewModel: MoonVmViewModel,
    accountStore: com.example.moonvm.auth.AppAccountStore,
    activeUid: String,
    isGoogleAccount: Boolean,
    userEmail: String,
    userName: String,
    onLocalSignOut: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val toast by viewModel.toastMessage.collectAsStateWithLifecycle()
    val prefsState by viewModel.prefsState.collectAsStateWithLifecycle()
    val hostsState by viewModel.hostsState.collectAsStateWithLifecycle()
    val showWizardOverride by viewModel.showWizardOverride.collectAsStateWithLifecycle()
    val globalSearch by viewModel.globalSearch.collectAsStateWithLifecycle()

    val selectedVmIdForDetails by viewModel.selectedVmIdForDetails.collectAsStateWithLifecycle()

    var currentRoute by rememberSaveable { mutableStateOf("dashboard") }
    var desktopPrefillHost by rememberSaveable { mutableStateOf<String?>(null) }
    var desktopPrefillPort by rememberSaveable { mutableStateOf<Int?>(null) }
    var isDesktopFullscreen by rememberSaveable { mutableStateOf(false) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }

    val localServerStatus by viewModel.localServerStatus.collectAsStateWithLifecycle()
    val inFullscreenDesktop = isDesktopFullscreen && currentRoute == "desktop"
    val view = LocalView.current

    LaunchedEffect(Unit) {
        viewModel.checkLocalServer()
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute != "desktop" && isDesktopFullscreen) {
            isDesktopFullscreen = false
        }
    }

    DisposableEffect(inFullscreenDesktop, view) {
        val window = context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            if (inFullscreenDesktop) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (inFullscreenDesktop && window != null) {
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(toast) {
        val msg = toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    val prefs = (prefsState as? UiState.Success)?.data
    val hosts = (hostsState as? UiState.Success)?.data ?: emptyList()
    var useLegacyWizard by rememberSaveable { mutableStateOf(false) }
    val needsWizard = showWizardOverride || (prefsState is UiState.Success && prefs?.setupCompleted != true && hosts.isEmpty())

    if (currentRoute != "dashboard" && !needsWizard && !inFullscreenDesktop) {
        BackHandler { currentRoute = "dashboard" }
    }

    if (needsWizard) {
        Scaffold(
            containerColor = ObsidianCanvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.statusBars
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                if (useLegacyWizard) {
                    SetupWizardScreen(
                        viewModel = viewModel,
                        userEmail = userEmail,
                        onFinish = {
                            useLegacyWizard = false
                            currentRoute = "dashboard"
                        }
                    )
                } else {
                    WelcomeInitScreen(
                        viewModel = viewModel,
                        onContinueToOsLibrary = {
                            viewModel.savePreferences((prefs ?: com.example.moonvm.model.WorkspacePrefs()).copy(setupCompleted = true))
                            currentRoute = "os_library"
                        },
                        onContinueToDashboard = {
                            viewModel.savePreferences((prefs ?: com.example.moonvm.model.WorkspacePrefs()).copy(setupCompleted = true))
                            currentRoute = "dashboard"
                        }
                    )
                }
            }
        }
        return
    }

    val primaryDests = remember { MOONVM_DESTINATIONS.filter { it.primary } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF3B82F6).copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.08f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(LuminousCyan.copy(alpha = 0.11f), Color.Transparent),
                        center = Offset(size.width * 0.90f, size.height * 0.88f),
                        radius = size.maxDimension * 0.58f
                    )
                )
            }
    ) {
        val isExpanded = maxWidth >= 720.dp

        ModalNavigationDrawer(
            drawerState = drawerState,
            // Only allow gestures while open (prevents accidental edge-swipe opening); use top-left menu button to open.
            gesturesEnabled = drawerState.isOpen && !inFullscreenDesktop,
            scrimColor = Color.Black.copy(alpha = 0.56f),
            drawerContent = {
                ModalDrawerSheet(
                    drawerShape = RoundedCornerShape(topEnd = 30.dp, bottomEnd = 30.dp),
                    drawerContainerColor = Color(0xFF101621).copy(alpha = 0.96f),
                    drawerContentColor = MaterialTheme.colorScheme.onBackground,
                    drawerTonalElevation = 18.dp,
                    modifier = Modifier.width(304.dp)
                ) {
                    val destByRoute = remember { MOONVM_DESTINATIONS.associateBy { it.route } }
                    val drawerSections = remember {
                        listOf(
                            "WORKSPACE" to listOf("dashboard", "vms", "deploy", "desktop", "ssh", "files"),
                            "INFRASTRUCTURE" to listOf("auto_setup", "os_library", "storage", "iso", "snapshots", "network"),
                            "SYSTEM" to listOf("automation", "diagnostics", "errors", "logs", "settings")
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0xFF141E2E).copy(alpha = 0.88f),
                                        Color(0xFF0C121C).copy(alpha = 0.98f)
                                    )
                                )
                            )
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        // Modern understated Sidebar Header with unified app-blue depth
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.Transparent,
                                    shadowElevation = 8.dp,
                                    border = BorderStroke(
                                        0.9.dp,
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0xFF8AB8FF).copy(alpha = 0.50f),
                                                ElectricBlue.copy(alpha = 0.14f),
                                                Color.Black.copy(alpha = 0.35f)
                                            )
                                        )
                                    ),
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color(0xFF233E68),
                                                        Color(0xFF12233D)
                                                    )
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Outlined.Computer,
                                            contentDescription = null,
                                            tint = Color(0xFFDCEBFF),
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        "MoonVM",
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFEDF3FB)
                                    )
                                    Text(
                                        text = if (userName.isNotBlank()) userName else "Workstation",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF8295AF)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { scope.launch { drawerState.close() } }
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xFF182436),
                                    shadowElevation = 3.dp,
                                    border = BorderStroke(
                                        0.6.dp,
                                        Brush.verticalGradient(
                                            listOf(Color.White.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.30f))
                                        )
                                    ),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Close navigation menu",
                                            tint = Color(0xFFAEC0D8),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        drawerSections.forEachIndexed { sIdx, (title, routes) ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFF6B7F99),
                                modifier = Modifier.padding(start = 10.dp, bottom = 6.dp, top = if (sIdx == 0) 0.dp else 14.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color(0xFF111A28).copy(alpha = 0.88f),
                                shadowElevation = 6.dp,
                                border = BorderStroke(
                                    0.75.dp,
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xFF6EA3F2).copy(alpha = 0.18f),
                                            Color.White.copy(alpha = 0.05f),
                                            Color.Black.copy(alpha = 0.30f)
                                        )
                                    )
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)) {
                                    val items = routes.mapNotNull { destByRoute[it] }
                                    items.forEachIndexed { iIdx, dest ->
                                        val selected = currentRoute == dest.route
                                        Surface(
                                            shape = RoundedCornerShape(15.dp),
                                            color = Color.Transparent,
                                            shadowElevation = if (selected) 5.dp else 0.dp,
                                            border = if (selected) {
                                                BorderStroke(
                                                    0.8.dp,
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            Color(0xFF7CB4FF).copy(alpha = 0.42f),
                                                            ElectricBlue.copy(alpha = 0.16f)
                                                        )
                                                    )
                                                )
                                            } else null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(15.dp))
                                                .then(
                                                    if (selected) {
                                                        Modifier.background(
                                                            Brush.verticalGradient(
                                                                listOf(
                                                                    ElectricBlue.copy(alpha = 0.24f),
                                                                    ElectricBlueContainer.copy(alpha = 0.42f)
                                                                )
                                                            )
                                                        )
                                                    } else Modifier
                                                )
                                                .clickable {
                                                    currentRoute = dest.route
                                                    scope.launch { drawerState.close() }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                // Unified calm app-blue icon tile with subtle top-lit shadow depth
                                                Surface(
                                                    shape = RoundedCornerShape(9.dp),
                                                    color = Color.Transparent,
                                                    shadowElevation = if (selected) 7.dp else 4.dp,
                                                    border = BorderStroke(
                                                        0.75.dp,
                                                        Brush.verticalGradient(
                                                            if (selected) {
                                                                listOf(
                                                                    Color(0xFFB3D4FF).copy(alpha = 0.55f),
                                                                    ElectricBlue.copy(alpha = 0.22f),
                                                                    Color.Black.copy(alpha = 0.28f)
                                                                )
                                                            } else {
                                                                listOf(
                                                                    Color(0xFF7AAEF5).copy(alpha = 0.26f),
                                                                    Color.White.copy(alpha = 0.05f),
                                                                    Color.Black.copy(alpha = 0.36f)
                                                                )
                                                            }
                                                        )
                                                    ),
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.verticalGradient(
                                                                    if (selected) {
                                                                        listOf(
                                                                            Color(0xFF2F6BD0),
                                                                            Color(0xFF19428A)
                                                                        )
                                                                    } else {
                                                                        listOf(
                                                                            Color(0xFF1C2C45),
                                                                            Color(0xFF111C2E)
                                                                        )
                                                                    }
                                                                )
                                                            ),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            dest.icon,
                                                            contentDescription = null,
                                                            tint = if (selected) Color(0xFFF2F7FF) else Color(0xFF7FA9DE),
                                                            modifier = Modifier.size(17.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = dest.label,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    color = if (selected) Color(0xFFF1F6FC) else Color(0xFFC2D0E2),
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(
                                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                    contentDescription = null,
                                                    tint = if (selected) Color(0xFF8AB8FF) else Color(0xFF4C5E78),
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                        if (iIdx < items.lastIndex && !selected) {
                                            HorizontalDivider(
                                                color = Color(0xFF6EA3F2).copy(alpha = 0.06f),
                                                modifier = Modifier.padding(start = 54.dp, end = 10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        ) {
            Scaffold(
                containerColor = if (inFullscreenDesktop) Color.Black else Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = if (inFullscreenDesktop) WindowInsets(0, 0, 0, 0) else WindowInsets.statusBars,
                topBar = {
                    if (!inFullscreenDesktop) {
                        Surface(
                            color = SlateSurface.copy(alpha = 0.86f),
                            shadowElevation = 12.dp,
                            tonalElevation = 4.dp,
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.09f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!isExpanded) {
                                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                                Icon(Icons.Outlined.Menu, contentDescription = "Open navigation menu", tint = MaterialTheme.colorScheme.onBackground)
                                            }
                                        } else {
                                            Spacer(Modifier.width(12.dp))
                                        }
                                        Column {
                                            Text(
                                                text = MOONVM_DESTINATIONS.firstOrNull { it.route == currentRoute }?.label ?: "MoonVM",
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .background(
                                                            if (localServerStatus.authorized) StatusRunning else TextMuted,
                                                            RoundedCornerShape(50)
                                                        )
                                                )
                                                Text(
                                                    text = if (localServerStatus.authorized) "Local API online • ${hosts.size} host(s)"
                                                    else "Local API offline • ${hosts.size} host(s)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { showSearchBar = !showSearchBar }) {
                                            Icon(Icons.Outlined.Search, contentDescription = "Toggle search", tint = LuminousCyan)
                                        }
                                        IconButton(onClick = { currentRoute = "settings" }) {
                                            Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = TextSecondary)
                                        }
                                    }
                                }
                                AnimatedVisibility(
                                    visible = showSearchBar,
                                    enter = expandVertically(spring()) + fadeIn(),
                                    exit = shrinkVertically(spring()) + fadeOut()
                                ) {
                                    OutlinedTextField(
                                        value = globalSearch,
                                        onValueChange = { viewModel.setGlobalSearch(it) },
                                        placeholder = { Text("Search VMs, hosts, ISOs...") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!isExpanded && !inFullscreenDesktop) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = Color(0xFF141C29).copy(alpha = 0.90f),
                                shadowElevation = 22.dp,
                                tonalElevation = 10.dp,
                                border = BorderStroke(
                                    1.dp,
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.05f))
                                    )
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    primaryDests.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        val shortLabel = when (dest.route) {
                                            "dashboard" -> "Home"
                                            "vms" -> "VMs"
                                            "desktop" -> "VNC"
                                            "ssh" -> "SSH"
                                            else -> "Files"
                                        }
                                        val interaction = remember { MutableInteractionSource() }
                                        val pressed by interaction.collectIsPressedAsState()
                                        val scale by animateFloatAsState(
                                            targetValue = when {
                                                pressed -> 0.88f
                                                selected -> 1.05f
                                                else -> 1f
                                            },
                                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
                                            label = "dock_scale_${dest.route}"
                                        )
                                        val pillColor by animateColorAsState(
                                            targetValue = if (selected) ElectricBlueContainer.copy(alpha = 0.92f) else Color.Transparent,
                                            animationSpec = spring(dampingRatio = 0.85f),
                                            label = "dock_pill_${dest.route}"
                                        )
                                        val tint by animateColorAsState(
                                            targetValue = if (selected) LuminousCyan else TextSecondary,
                                            animationSpec = spring(dampingRatio = 0.85f),
                                            label = "dock_tint_${dest.route}"
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = pillColor,
                                            border = if (selected) BorderStroke(0.8.dp, LuminousCyan.copy(alpha = 0.35f)) else null,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(52.dp)
                                                .graphicsLayer {
                                                    scaleX = scale
                                                    scaleY = scale
                                                }
                                                .clickable(
                                                    interactionSource = interaction,
                                                    indication = null
                                                ) { currentRoute = dest.route }
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    dest.icon,
                                                    contentDescription = dest.label,
                                                    tint = tint,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    shortLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    color = if (selected) Color(0xFFF5F7FA) else TextSecondary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (inFullscreenDesktop) Modifier else Modifier.padding(innerPadding))
                ) {
                    if (isExpanded && !inFullscreenDesktop) {
                        NavigationRail(
                            containerColor = SlateSurface,
                            modifier = Modifier.fillMaxHeight().verticalScroll(rememberScrollState())
                        ) {
                            Spacer(Modifier.height(8.dp))
                            MOONVM_DESTINATIONS.forEach { dest ->
                                NavigationRailItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { currentRoute = dest.route },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label.split(" ").first(), style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = currentRoute,
                        transitionSpec = {
                            val fromIdx = MOONVM_DESTINATIONS.indexOfFirst { it.route == initialState }.coerceAtLeast(0)
                            val toIdx = MOONVM_DESTINATIONS.indexOfFirst { it.route == targetState }.coerceAtLeast(0)
                            val forward = toIdx >= fromIdx
                            val slideSpec = spring<androidx.compose.ui.unit.IntOffset>(
                                dampingRatio = 0.86f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            (fadeIn(spring(dampingRatio = 0.86f)) +
                                slideInHorizontally(slideSpec) { if (forward) it / 18 else -it / 18 } +
                                scaleIn(spring(dampingRatio = 0.86f), initialScale = 0.97f)) togetherWith
                                (fadeOut(spring(dampingRatio = 0.90f)) +
                                    slideOutHorizontally(slideSpec) { if (forward) -it / 24 else it / 24 } +
                                    scaleOut(spring(), targetScale = 0.985f))
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        label = "tab_route_animation"
                    ) { route ->
                        when (route) {
                            "dashboard" -> DashboardScreen(viewModel) { currentRoute = it }
                            "auto_setup" -> AutoSetupScreen(viewModel) { currentRoute = it }
                            "deploy" -> DeployScreen(viewModel) { currentRoute = it }
                            "os_library" -> OsLibraryScreen(viewModel) { currentRoute = it }
                            "vms" -> VmManagerScreen(
                                viewModel = viewModel,
                                onOpenDesktop = { vm ->
                                    val host = hosts.firstOrNull { it.id == vm.hostId }
                                    desktopPrefillHost = host?.address ?: "127.0.0.1"
                                    desktopPrefillPort = vm.vncPort.toInt()
                                    currentRoute = "desktop"
                                },
                                onOpenLocalDesktop = { port ->
                                    desktopPrefillHost = "127.0.0.1"
                                    desktopPrefillPort = port
                                    currentRoute = "desktop"
                                },
                                onOpenDetails = { vm ->
                                    viewModel.openVmDetails(vm.id)
                                    currentRoute = "vm_details"
                                },
                                onOpenAutoSetup = { currentRoute = "auto_setup" },
                                onOpenSsh = { currentRoute = "ssh" }
                            )
                            "vm_details" -> VmDetailsScreen(
                                viewModel = viewModel,
                                vmId = selectedVmIdForDetails.orEmpty(),
                                onBack = { currentRoute = "vms" },
                                onOpenDesktop = { vm ->
                                    val host = hosts.firstOrNull { it.id == vm.hostId }
                                    desktopPrefillHost = host?.address ?: "127.0.0.1"
                                    desktopPrefillPort = vm.vncPort.toInt()
                                    currentRoute = "desktop"
                                },
                                onOpenSsh = { currentRoute = "ssh" }
                            )
                            "desktop" -> RemoteDesktopScreen(
                                viewModel = viewModel,
                                prefillHost = desktopPrefillHost,
                                prefillPort = desktopPrefillPort,
                                isFullscreen = inFullscreenDesktop,
                                onFullscreenChange = { isDesktopFullscreen = it }
                            )
                            "ssh" -> SshTerminalScreen(viewModel)
                            "files" -> FileManagerScreen(viewModel)
                            "storage" -> StorageScreen(viewModel)
                            "iso" -> IsoLibraryScreen(viewModel)
                            "snapshots" -> SnapshotsScreen(viewModel)
                            "network" -> NetworkScreen(viewModel)
                            "automation" -> AutomationCenterScreen(viewModel) { currentRoute = it }
                            "diagnostics" -> DiagnosticsScreen(viewModel)
                            "errors" -> ErrorCenterScreen(viewModel) { currentRoute = it }
                            "logs" -> SystemLogsScreen(viewModel)
                            "settings" -> SettingsScreen(
                                viewModel = viewModel,
                                accountStore = accountStore,
                                activeUid = activeUid,
                                isGoogleAccount = isGoogleAccount,
                                userEmail = userEmail,
                                userName = userName,
                                onSignOut = {
                                    if (isGoogleAccount) {
                                        signOut(credentialManager, scope) {
                                            onLocalSignOut()
                                        }
                                    } else {
                                        onLocalSignOut()
                                    }
                                },
                                onDeleteFirebaseAccount = {
                                    if (!isGoogleAccount) {
                                        accountStore.deleteAccount(activeUid)
                                        onLocalSignOut()
                                    } else {
                                        val u = Firebase.auth.currentUser
                                        if (u != null) {
                                            u.delete().addOnCompleteListener { task ->
                                                if (task.isSuccessful) {
                                                    accountStore.deleteAccount(activeUid)
                                                    viewModel.notify("Account deleted")
                                                    signOut(credentialManager, scope) {
                                                        onLocalSignOut()
                                                    }
                                                } else {
                                                    viewModel.notify(
                                                        task.exception?.message
                                                            ?: "Re-sign in required to delete Google account"
                                                    )
                                                }
                                            }
                                        } else {
                                            accountStore.deleteAccount(activeUid)
                                            onLocalSignOut()
                                        }
                                    }
                                },
                                onKillAllExit = {
                                    val activeHost = hosts.firstOrNull()
                                    viewModel.killAllAndPrepareExit(activeHost) {
                                        context.findActivity()?.finishAffinity()
                                        exitProcess(0)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
