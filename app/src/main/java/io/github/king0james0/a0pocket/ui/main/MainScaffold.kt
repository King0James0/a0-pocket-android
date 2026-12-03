package io.github.king0james0.a0pocket.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.king0james0.a0pocket.chats.ChatsHub
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.inbox.WhatsNewText
import io.github.king0james0.a0pocket.live.Live
import io.github.king0james0.a0pocket.ui.chat.ChatDrawerContent
import io.github.king0james0.a0pocket.ui.chat.ChatHistoryScreen
import io.github.king0james0.a0pocket.ui.chats.ChatThreadScreen
import io.github.king0james0.a0pocket.ui.tasks.TaskDetailScreen
import io.github.king0james0.a0pocket.ui.notifications.WhatsNewDialog
import io.github.king0james0.a0pocket.ui.settings.SettingsScreen
import io.github.king0james0.a0pocket.ui.tasks.TaskComposerScreen
import io.github.king0james0.a0pocket.ui.tasks.TasksScreen
import io.github.king0james0.a0pocket.ui.terminal.TerminalScreen
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.launch

private const val ROUTE_CHAT = "chat"
private const val ROUTE_CHATS = "chats"

// Routes a notification deep-link is allowed to target.
private val DEEP_LINK_ROUTES = setOf(ROUTE_CHAT, "tasks", "terminal", "status")

@Composable
fun MainScaffold(onForgotten: () -> Unit = {}) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The bell's count comes from the what-is-new list, which Live.line reads on every open (A2, A8).

    // Custom drawer state. Plain boolean — drawer opens only via the
    // hamburger callback (programmatic), closes on scrim tap / back
    // gesture / row select / nav. No gesture-based open at all, so no
    // gesture competition with row buttons.
    var drawerOpen by remember { mutableStateOf(false) }

    // Single navigation helper shared by the drawer entries and the chat
    // history screen. Closes the drawer, then navigates single-top so re-
    // selecting the current destination is a no-op.
    val navigate: (String) -> Unit = { route ->
        drawerOpen = false
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Notification-tap deep link: navigate to the pending route, then clear
    // the pending value so re-composition doesn't loop.
    val pendingTab by ConfigManager.pendingInitialTabFlow.collectAsStateWithLifecycle()
    LaunchedEffect(pendingTab) {
        val target = pendingTab ?: return@LaunchedEffect
        if (target in DEEP_LINK_ROUTES && currentRoute != target) {
            navigate(target)
        }
        ConfigManager.pendingInitialTab = null
    }

    // Notification-tap → open the bell modal. Driven by an intent extra
    // set in A0PocketService.firePushNotification for webui_bell rows.
    val pendingBell by ConfigManager.pendingShowNotificationsFlow.collectAsStateWithLifecycle()
    LaunchedEffect(pendingBell) {
        if (pendingBell) {
            Live.inbox.show()
            ConfigManager.pendingShowNotifications = false
        }
    }

    // Drawer state from the data-layer singletons; no VM plumbing at this
    // level.
    // A5: the chat list and every chat's state come from the new contract (chats/ChatsHub).
    val chats by ChatsHub.chats.collectAsStateWithLifecycle()
    val contexts = remember(chats) { ChatsHub.drawerRows(chats) }
    val activeContextId by ConfigManager.activeChatContextFlow.collectAsStateWithLifecycle()
    val openView = remember(activeContextId) { ChatsHub.store.view(activeContextId.ifBlank { "-" }) }
    val streaming = openView.collectAsStateWithLifecycle().value.running

    // Refresh contexts whenever the drawer opens so A0's auto-rename of new
    // chats (which runs in an async background task during the first turn)
    // is visible next time the user looks at the list.
    LaunchedEffect(drawerOpen) {
        if (drawerOpen) ChatsHub.refresh()
    }

    // Also refresh right after a reply lands, since A0 finishes the rename
    // around the same time.
    LaunchedEffect(streaming) {
        if (!streaming) {
            kotlinx.coroutines.delay(1500)
            ChatsHub.refresh()
        }
    }

    // Shared chat actions used by both the drawer and the history screen.
    val openChat: (String) -> Unit = { id ->
        ConfigManager.activeChatContext = id
        scope.launch { Live.inbox.markChatRead(id) }          // CONTRACT inbox_mark_read context_id
        navigate(ROUTE_CHAT)
    }
    val createChat: () -> Unit = {
        // Lazy creation: enter compose mode against a blank context. The
        // server context is created on the first send (ChatsHub.firstSend),
        // so opening New chat and backing out leaves no empty phantom behind.
        ConfigManager.activeChatContext = ""
        ConfigManager.composingNewChat = true
        navigate(ROUTE_CHAT)
    }
    val deleteChat: (String) -> Unit = { id ->
        scope.launch {
            val wasActive = id == activeContextId
            if (ChatsHub.delete(id) && wasActive) {
                // Fall back to whichever chat is now first in the list, or to a New chat when none is left.
                ConfigManager.activeChatContext = ChatsHub.chats.value.firstOrNull()?.id ?: ""
            }
        }
    }

    // System back gesture closes the drawer.
    BackHandler(enabled = drawerOpen) { drawerOpen = false }

    Box(modifier = Modifier.fillMaxSize().imePadding()) {
        Scaffold(
            containerColor = A0PocketColors.Background,
            // Each screen renders its own A0PocketScaffold which already
            // applies system-bar insets. Without this, the nav-bar inset is
            // counted twice and the composer floats too high above the
            // gesture bar.
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { pad ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(A0PocketColors.Background)
                    .padding(pad)
            ) {
                NavHost(navController = navController, startDestination = ROUTE_CHAT) {
                    composable(ROUTE_CHAT) {
                        // B14 + B22: a blank id is a New chat; nothing exists on the server until its first send.
                        ChatThreadScreen(
                            contextId = activeContextId.ifBlank { null },
                            title = chats.firstOrNull { it.id == activeContextId }?.name?.ifBlank { null } ?: "Chat",
                            onMenu = { drawerOpen = true },
                            onCreated = { id ->
                                ConfigManager.activeChatContext = id
                                ConfigManager.composingNewChat = false
                            },
                        )
                    }
                    composable(ROUTE_CHATS) {
                        ChatHistoryScreen(
                            contexts = contexts,
                            activeContextId = activeContextId,
                            onMenu = { drawerOpen = true },
                            onSelect = openChat,
                            onDelete = deleteChat,
                            onNewChat = createChat,
                            onClose = { navigate(ROUTE_CHAT) },
                            onRefresh = { scope.launch { ChatsHub.refresh() } },
                        )
                    }
                    composable("tasks") {
                        TasksScreen(
                            onCompose = { navController.navigate("tasks/new") },
                            onOpen = { navController.navigate("tasks/one/$it") },
                            onMenu = { drawerOpen = true },
                        )
                    }
                    composable("tasks/new") {
                        TaskComposerScreen(onBack = { navController.popBackStack() })
                    }
                    composable("tasks/one/{id}") { entry ->
                        TaskDetailScreen(
                            taskId = entry.arguments?.getString("id").orEmpty(),
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable("terminal") { TerminalScreen(onMenu = { drawerOpen = true }) }
                    composable("status") { SettingsScreen(onMenu = { drawerOpen = true }, onForgotten = onForgotten) }
                }
            }
        }

        // Global notifications dialog. Lives at MainScaffold level so it's
        // shared across all screens and can be opened from a notification
        // tap (deep-link path) the same way as a bell-icon tap.
        val bellOpen by Live.inbox.open.collectAsStateWithLifecycle()
        if (bellOpen) {
            WhatsNewDialog(onDismiss = { Live.inbox.hide() }, onOpen = { target ->
                when (target) {
                    is WhatsNewText.Target.Chat -> openChat(target.contextId)
                    is WhatsNewText.Target.Task -> navController.navigate("tasks/one/${target.uuid}")
                    WhatsNewText.Target.Nothing -> Unit
                }
            })
        }

        // Custom drawer overlay. Animates in/out; tapping the scrim closes.
        // Available on every screen now that the bottom bar is gone.
        CustomChatDrawer(
            open = drawerOpen,
            onDismiss = { drawerOpen = false }
        ) {
            ChatDrawerContent(
                contexts = contexts,
                activeContextId = activeContextId,
                onNewChat = createChat,
                onOpenChats = { navigate(ROUTE_CHATS) },
                onOpenTasks = { navigate("tasks") },
                onOpenTerminal = { navigate("terminal") },
                onOpenStatus = { navigate("status") },
                onSelectChat = openChat,
                onRefresh = { scope.launch { ChatsHub.refresh() } }
            )
        }
    }
}

/**
 * Minimal drawer overlay: scrim + sliding sheet, both animated by
 * `animateFloatAsState`. No gesture handling — the only way to open is
 * via the `open=true` parameter, and the only way to close is via the
 * scrim's click handler or external state change (BackHandler, row
 * select, etc.). This avoids all of Material 3 ModalNavigationDrawer's
 * gesture-ambiguity problems (accidental swipe-open, drag-close eating
 * button taps in the drawer body).
 */
@Composable
private fun CustomChatDrawer(
    open: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val sheetWidth = 300.dp
    val density = LocalDensity.current
    val sheetWidthPx = with(density) { sheetWidth.toPx() }

    val animatedProgress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "drawerProgress"
    )

    if (animatedProgress <= 0f) return

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f * animatedProgress))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        // Sheet, translated by (1 - progress) * width so it slides in from the left
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(sheetWidth)
                .graphicsLayer {
                    translationX = -sheetWidthPx * (1f - animatedProgress)
                }
                .background(A0PocketColors.Surface)
        ) {
            content()
        }
    }
}
