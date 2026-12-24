package io.github.king0james0.a0pocket.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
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
import io.github.king0james0.a0pocket.live.PocketServer
import io.github.king0james0.a0pocket.notices.Notices
import io.github.king0james0.a0pocket.notices.TaskWatch
import io.github.king0james0.a0pocket.ui.chat.ChatDrawerContent
import io.github.king0james0.a0pocket.ui.chat.ChatHistoryScreen
import io.github.king0james0.a0pocket.ui.chats.ChatThreadScreen
import io.github.king0james0.a0pocket.ui.tasks.TaskDetailScreen
import io.github.king0james0.a0pocket.ui.notifications.WhatsNewDialog
import io.github.king0james0.a0pocket.ui.settings.LiteModelScreen
import io.github.king0james0.a0pocket.ui.settings.MemoryScreen
import io.github.king0james0.a0pocket.ui.settings.SettingsScreen
import io.github.king0james0.a0pocket.ui.about.AboutScreen
import io.github.king0james0.a0pocket.ui.chats.DeleteChatDialog
import io.github.king0james0.a0pocket.ui.tasks.TaskComposerScreen
import io.github.king0james0.a0pocket.ui.tasks.TasksScreen
import io.github.king0james0.a0pocket.ui.terminal.TerminalScreen
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val ROUTE_CHAT = "chat"
private const val ROUTE_CHATS = "chats"
private const val ROUTE_ARCHIVED = "chats/archived"

@Composable
fun MainScaffold(onForgotten: () -> Unit = {}, onSetup: (lite: Boolean) -> Unit = {}, onSwitched: () -> Unit = {}) {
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


    // Drawer state from the data-layer singletons; no VM plumbing at this
    // level.
    // A5: the chat list and every chat's state come from the new contract (chats/ChatsHub).
    val chats by ChatsHub.chats.collectAsStateWithLifecycle()
    val seen by ConfigManager.seenFlow.collectAsStateWithLifecycle()
    val activeContextId by ConfigManager.activeChatContextFlow.collectAsStateWithLifecycle()
    val openId = if (currentRoute == ROUTE_CHAT) activeContextId else ""          // N4: the chat on the screen
    val contexts = remember(chats, seen, openId) { ChatsHub.drawerRows(chats, seen, openId) }
    val projects by ChatsHub.projects.collectAsStateWithLifecycle()                    // B5a: the folders
    val foldersOff by ChatsHub.foldersOff.collectAsStateWithLifecycle()
    val openView = remember(activeContextId) { ChatsHub.store.view(activeContextId.ifBlank { "-" }) }
    // only these two: a reply that grows must not draw the whole main screen again for each piece
    val streaming by remember(openView) { openView.map { it.running }.distinctUntilChanged() }.collectAsStateWithLifecycle(openView.value.running)
    val version by remember(openView) { openView.map { it.logVersion }.distinctUntilChanged() }.collectAsStateWithLifecycle(openView.value.logVersion)

    // N4: what the open chat shows is read
    LaunchedEffect(openId, version) {
        val v = version
        if (openId.isNotBlank() && v != null) ConfigManager.markSeen(openId, v)
    }

    // Refresh contexts whenever the drawer opens so A0's auto-rename of new
    // chats (which runs in an async background task during the first turn)
    // is visible next time the user looks at the list. N4: while the drawer
    // or a chat list is on the screen, read it again every 10 s for the marks.
    val listOnScreen = drawerOpen || currentRoute == ROUTE_CHATS || currentRoute == ROUTE_ARCHIVED
    LaunchedEffect(drawerOpen) {
        if (drawerOpen) ChatsHub.refresh()
    }
    LaunchedEffect(listOnScreen) {
        while (listOnScreen) {
            kotlinx.coroutines.delay(10_000)
            io.github.king0james0.a0pocket.util.LogCollector.d("Marks", "chat list read again (a list is on the screen)")
            ChatsHub.refresh()
        }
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
    // N1-N3: a tapped notice opens its chat or task; one of the other path (server or A0 Lite) changes to that path first
    val tapped by Notices.open.collectAsStateWithLifecycle()
    LaunchedEffect(tapped) {
        val to = tapped ?: return@LaunchedEffect
        if (!to.lite && PocketServer.url == null) return@LaunchedEffect Unit.also { Notices.open.value = null }      // disconnected meanwhile
        if (to.lite != ConfigManager.liteMode) {
            ConfigManager.liteMode = to.lite
            return@LaunchedEffect onSwitched()                 // the new screen of that path finds the notice again
        }
        Notices.open.value = null
        when (val target = to.target) {
            is WhatsNewText.Target.Chat -> openChat(target.contextId)
            is WhatsNewText.Target.Task -> navController.navigate("tasks/one/${target.uuid}")
            WhatsNewText.Target.Nothing -> Unit
        }
    }
    LifecycleResumeEffect(openId) {
        if (openId.isNotBlank()) Notices.seen(context, openId)
        onPauseOrDispose {}
    }
    LifecycleStartEffect(Unit) {
        TaskWatch.refresh()
        onStopOrDispose {}
    }
    // D1 (James, 2026-12-22: a swipe lost him a chat): the drawer, the Chats list and Archived ask first
    var deleting by remember { mutableStateOf<String?>(null) }
    val deleteChat: (String) -> Unit = { deleting = it }
    deleting?.let { id ->
        DeleteChatDialog(onDismiss = { deleting = null }) {
            deleting = null
            scope.launch {
                val wasActive = id == activeContextId
                if (ChatsHub.delete(id) && wasActive) {
                    // Fall back to whichever chat is now first in the list, or to a New chat when none is left.
                    ConfigManager.activeChatContext = ChatsHub.chats.value.firstOrNull()?.id ?: ""
                }
            }
        }
    }

    // N3: swipe right on a row: Archive / Unarchive, as the chat menu does; a failure says its sentence
    val archiveChat: (String, Boolean) -> Unit = { id, on ->
        scope.launch {
            ChatsHub.change(id, "archived", kotlinx.serialization.json.JsonPrimitive(on))
                .onFailure { android.widget.Toast.makeText(context, io.github.king0james0.a0pocket.chats.MenuText.error(it), android.widget.Toast.LENGTH_LONG).show() }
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
                            onModel = { navController.navigate("model") },
                            // the menu's Delete: the same fall-back as the lists' delete
                            onDeleted = { ConfigManager.activeChatContext = ChatsHub.chats.value.firstOrNull()?.id ?: "" },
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
                            onOpenArchived = { navigate(ROUTE_ARCHIVED) },
                            onArchive = archiveChat,
                            projects = projects,
                            foldersOff = foldersOff,
                            onNewChatIn = { name -> scope.launch { ChatsHub.newChatIn(name)?.let(openChat) } },
                            onNewProject = { t, d, c -> ChatsHub.createProject(t, d, c).exceptionOrNull()?.let { it.message ?: "It did not work." } },
                        )
                    }
                    composable(ROUTE_ARCHIVED) {                    // U3: the archived chats
                        ChatHistoryScreen(
                            contexts = contexts,
                            activeContextId = activeContextId,
                            onMenu = { drawerOpen = true },
                            onSelect = openChat,
                            onDelete = deleteChat,
                            onNewChat = createChat,
                            onClose = { navigate(ROUTE_CHATS) },
                            onRefresh = { scope.launch { ChatsHub.refresh() } },
                            archivedView = true,
                            onBack = { navigate(ROUTE_CHATS) },
                            onArchive = archiveChat,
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
                    composable("status") {
                        SettingsScreen(onMenu = { drawerOpen = true }, onForgotten = onForgotten,
                            onAbout = { navController.navigate("about") }, onModel = { navController.navigate("model") },
                            onMemory = { navController.navigate("memory") }, onSetup = onSetup, onSwitched = onSwitched)
                    }
                    composable("about") { AboutScreen(onBack = { navController.popBackStack() }) }
                    composable("memory") { MemoryScreen(onBack = { navController.popBackStack() }) }     // K2
                    composable("model") { LiteModelScreen(onBack = { navController.popBackStack() }) }    // L5
                }
            }
        }

        // The What-is-new dialog. Lives at MainScaffold level so every screen's bell opens the same one.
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
                onRefresh = { scope.launch { ChatsHub.refresh() } },
                onDeleteChat = deleteChat,
                onOpenArchived = { navigate(ROUTE_ARCHIVED) },
                onArchiveChat = archiveChat,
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

    // U4: a swipe to the left closes the drawer. A Recent row that is swiped consumes its own drag (its trash
    // button), so this one never sees it.
    val closePx = with(density) { 64.dp.toPx() }
    Box(modifier = Modifier.fillMaxSize().pointerInput(Unit) {
        var dx = 0f
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f },
            onDragEnd = { if (dx <= -closePx) onDismiss() },
            onHorizontalDrag = { _, d -> dx += d },
        )
    }) {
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
