package com.heysada.rafiq.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.heysada.rafiq.Rafiq
import com.heysada.rafiq.chat.ChatSession
import com.heysada.rafiq.chat.ChatState
import com.heysada.rafiq.chat.Connection
import com.heysada.rafiq.chat.MessageGroup
import com.heysada.rafiq.chat.canEdit
import com.heysada.rafiq.chat.canRegenerate
import com.heysada.rafiq.chat.groupsOf
import com.heysada.rafiq.model.AppInfo
import com.heysada.rafiq.model.Audience
import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.Chat
import com.heysada.rafiq.model.ChatFile
import com.heysada.rafiq.model.MemberRole
import com.heysada.rafiq.model.Mention
import com.heysada.rafiq.model.MentionKind
import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.OutgoingMessage
import com.heysada.rafiq.model.Person
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.Scopes
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.Thing
import com.heysada.rafiq.model.ThingRef
import com.heysada.rafiq.model.ToolProgressPart
import com.heysada.rafiq.model.Visibility
import com.heysada.rafiq.model.WaitingOn
import com.heysada.rafiq.net.RafiqException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.view.Bundle
import ui.view.Mode
import ui.view.RegionLook
import ui.view.ScreenNode
import ui.view.region
import ui.view.screen

/**
 * The chats, laid out as the ChatGPT and Claude apps are: it opens on a new chat (a greeting and
 * [suggestions] over the composer), made on the server only when the first message goes; the bar
 * opens the list of chats and starts a new one. [chatId] opens that chat at once; [onClose] puts a
 * close button on the bar. The composer writes to the AI or to the team, `@`-mentions people, the
 * assistant and the product's things (posts, tickets: found by their titles as the person types),
 * attaches files ([attachments]), replies, and edits the viewer's own messages; a message's menu
 * asks the AI again and saves an answer to the knowledge. [ask] opens a new chat about the things
 * it names, and [onAsked] says it was taken. The screens wear the app's design (see [RafiqTheme]).
 * [onOpenChats]: the host shows the chats itself ([RafiqChatList], a screen of its own), so the
 * bar's leading button is a back that calls it instead of opening them here.
 */
@Composable
public fun RafiqChatScreen(
    rafiq: Rafiq,
    modifier: Modifier = Modifier,
    chatId: String? = null,
    onClose: (() -> Unit)? = null,
    attachments: AttachmentPicker? = null,
    voice: VoiceRecorder? = rememberVoiceRecorder(),
    strings: (String?) -> RafiqStrings = RafiqStrings::of,
    ask: RafiqAsk? = null,
    onAsked: () -> Unit = {},
    suggestions: List<String> = emptyList(),
    onOpenChats: (() -> Unit)? = null,
) {
    val app = appOf(rafiq)
    // A chat is its client's: another client (a host switching products) opens on its own new chat.
    var open by remember(rafiq, chatId) { mutableStateOf(chatId) }
    var listing by remember(rafiq) { mutableStateOf(false) }
    var about by remember(rafiq) { mutableStateOf<List<Thing>>(emptyList()) }
    // What the new chat's first message said, shown while the chat it made is read.
    var sent by remember(rafiq) { mutableStateOf<String?>(null) }
    // Each new chat is a fresh screen, so a second "new chat" clears the first one's words.
    var fresh by remember(rafiq) { mutableStateOf(0) }
    LaunchedEffect(ask) {
        val asked = ask ?: return@LaunchedEffect
        about = asked.things
        open = null
        listing = false
        fresh++
        onAsked()
    }
    Designed(rafiq, app, strings, modifier) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val newChat: () -> Unit = {
                open = null
                listing = false
                about = emptyList()
                sent = null
                fresh++
            }
            if (listing) {
                ChatList(rafiq, current = open, onOpen = {
                    open = it
                    listing = false
                    about = emptyList()
                    sent = null
                }, onNew = newChat, onBack = { listing = false }, onGone = {
                    open = null
                    about = emptyList()
                    sent = null
                    fresh++
                })
            } else {
                key(rafiq, open, fresh) {
                    Conversation(
                        rafiq = rafiq,
                        app = app,
                        chatId = open,
                        attachments = attachments,
                        voice = voice,
                        about = about,
                        suggestions = suggestions,
                        sent = sent,
                        onCreated = { id, text ->
                            sent = text
                            about = emptyList()
                            open = id
                        },
                        onOpenChats = onOpenChats ?: { listing = true },
                        hostsChats = onOpenChats != null,
                        onNewChat = newChat,
                        onClose = onClose,
                    )
                }
            }
        }
    }
}

/**
 * The list of chats as a screen of the host's own: the viewer's mentions, then their chats. [onOpen]
 * opens one and [onNew] starts one (the host shows [RafiqChatScreen] for either); [onBack] puts a
 * back button on the bar.
 */
@Composable
public fun RafiqChatList(
    rafiq: Rafiq,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    strings: (String?) -> RafiqStrings = RafiqStrings::of,
) {
    val app = appOf(rafiq)
    Designed(rafiq, app, strings, modifier) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ChatList(rafiq, current = null, onOpen = onOpen, onNew = onNew, onBack = onBack, onGone = {})
        }
    }
}

/** How long a tapped row stays the only one that opens. */
private const val OPEN_AGAIN_MILLIS = 800L

/**
 * A host's "ask about this" link: a new chat opens with [things] in its composer, for the person
 * to write their question about. Each call site makes a new one, so the same things can be asked
 * about again.
 */
public class RafiqAsk(public val things: List<Thing>)

/** A failure in the person's words: the server's when it gave some. */
internal fun RafiqStrings.failure(e: Throwable): String = (e as? RafiqException)?.message?.takeIf { e.status in CLIENT_ERRORS } ?: somethingWrong

/** A refusal the person can act on (a 4xx) is shown in the server's words; anything else is generic. */
private val CLIENT_ERRORS = 400..499

/**
 * The list of chats: the mentions of the viewer first, then their chats, newest first, kept live by
 * the list's stream (a new chat, a new message, a rename elsewhere). Each row's menu ("⋯", or a long
 * press) renames it, deletes it (its owner) or leaves it (a member of a private chat); the row
 * changes at once and comes back if the server says no. [current] is the chat open behind the list;
 * [onGone] says the viewer deleted or left it.
 */
@Composable
private fun ChatList(rafiq: Rafiq, current: String?, onOpen: (String) -> Unit, onNew: () -> Unit, onBack: (() -> Unit)?, onGone: (String) -> Unit) {
    val strings = rafiqStrings
    val session = remember(rafiq) { rafiq.chatList() }
    DisposableEffect(session) {
        session.start()
        onDispose { session.close() }
    }
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // The first tap opens the chat; a second one before it does is the same tap.
    var opening by remember { mutableStateOf<String?>(null) }
    val openOnce: (String) -> Unit = { id ->
        if (opening == null) {
            opening = id
            onOpen(id)
        }
    }
    // A host's list stays under the chat it pushed: back on it, a row opens again.
    LaunchedEffect(opening) {
        if (opening != null) {
            delay(OPEN_AGAIN_MILLIS)
            opening = null
        }
    }
    var renaming by remember { mutableStateOf<Chat?>(null) }
    var removing by remember { mutableStateOf<Chat?>(null) }
    val act: (suspend () -> Unit) -> Unit = { block ->
        scope.launch { runCatching { block() }.onFailure { snackbar.showSnackbar(strings.failure(it)) } }
    }
    Scaffold(
        topBar = {
            Bar(strings.chats, null, onBack, strings.back) {
                BarIcon(RafiqIcons.NewChat, strings.newChat, onNew, Modifier.testTag("new-chat"))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = state.chats
        val mentions = state.mentions
        Box(Modifier.padding(padding).fillMaxSize().testTag("chats")) {
            when {
                !state.loaded && state.failed -> Retry(strings.somethingWrong) { scope.launch { session.reload() } }

                !state.loaded -> SkeletonRows()

                list.isEmpty() && mentions.isEmpty() -> Centered {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(strings.noChats, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onNew) { Text(strings.startChat) }
                    }
                }

                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (mentions.isNotEmpty()) {
                        item { Header(strings.mentions) }
                        items(mentions, key = { "m-" + it.id }) { mention ->
                            Column(Modifier.fillMaxWidth().clickable(enabled = opening == null) { openOnce(mention.chatId) }.padding(20.dp, 10.dp)) {
                                Text(
                                    mention.authorName + " · " + mention.chatTitle.ifBlank { strings.untitled },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(mention.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        item { Header(strings.chats) }
                    }
                    items(list, key = { it.id }) { chat ->
                        ChatRow(
                            chat = chat,
                            current = chat.id == current,
                            opening = opening,
                            pending = chat.id in state.pending,
                            onOpen = { openOnce(chat.id) },
                            onRename = { renaming = chat },
                            onRemove = { removing = chat },
                        )
                    }
                }
            }
        }
    }
    renaming?.let { chat ->
        RenameDialog(chat, onDismiss = { renaming = null }) { title ->
            renaming = null
            act { session.rename(chat.id, title) }
        }
    }
    removing?.let { chat ->
        val owner = chat.role == MemberRole.Owner
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(if (owner) strings.deleteChat else strings.leaveChat) },
            text = {
                Text(
                    when {
                        !owner -> strings.leaveChatBody
                        chat.visibility == Visibility.Team -> strings.deleteTeamChatBody
                        else -> strings.deleteChatBody
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        act {
                            if (owner) session.delete(chat.id) else session.leave(chat.id)
                            if (chat.id == current) onGone(chat.id)
                        }
                    },
                    modifier = Modifier.testTag("remove-confirm"),
                ) { Text(if (owner) strings.delete else strings.leave, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(strings.cancel) } },
        )
    }
}

/** Who may do what to a chat from the list: anyone renames; the owner deletes; a private chat's member leaves. */
internal enum class RowAction { Rename, Delete, Leave }

internal fun Chat.actions(): List<RowAction> = buildList {
    add(RowAction.Rename)
    when {
        role == MemberRole.Owner -> add(RowAction.Delete)
        role == MemberRole.Member && visibility == Visibility.Private -> add(RowAction.Leave)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    chat: Chat,
    current: Boolean,
    opening: String?,
    pending: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val strings = rafiqStrings
    var menu by remember { mutableStateOf(false) }
    val highlighted = opening == chat.id || current
    Row(
        Modifier.fillMaxWidth()
            .background(if (highlighted) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(enabled = opening == null && !pending, onClick = onOpen, onLongClick = { menu = true })
            .padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .alpha(if (pending) PENDING_ALPHA else 1f)
            .testTag("chat-${chat.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            chat.title.ifBlank { strings.untitled },
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(vertical = 10.dp).testTag("chat-title-${chat.id}"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (opening == chat.id || pending) {
            CircularProgressIndicator(Modifier.padding(horizontal = 4.dp).size(16.dp), strokeWidth = 2.dp)
        } else if (chat.unread > 0) {
            Badge { Text(chat.unread.toString()) }
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = !pending, modifier = Modifier.testTag("chat-menu-${chat.id}")) {
                Icon(RafiqIcons.More, contentDescription = strings.chatOptions, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for (action in chat.actions()) {
                    val (label, run) = when (action) {
                        RowAction.Rename -> strings.rename to onRename
                        RowAction.Delete -> strings.delete to onRemove
                        RowAction.Leave -> strings.leave to onRemove
                    }
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            menu = false
                            run()
                        },
                        modifier = Modifier.testTag("chat-${action.name.lowercase()}-${chat.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(chat: Chat, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val strings = rafiqStrings
    var title by remember(chat.id) { mutableStateOf(chat.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.renameChat) },
        text = {
            OutlinedTextField(
                title,
                { title = it.take(MAX_TITLE) },
                label = { Text(strings.title) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("rename-title"),
            )
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && title.trim() != chat.title,
                onClick = { onSave(title.trim()) },
                modifier = Modifier.testTag("rename-save"),
            ) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } },
    )
}

private const val MAX_TITLE = 200

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp),
    )
}

@Composable
internal fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun Retry(text: String, onRetry: () -> Unit) {
    Centered {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text)
            Button(onClick = onRetry) { Text(rafiqStrings.retry) }
        }
    }
}

/** What the composer sends. */
internal class Draft(
    val text: String,
    val audience: Audience = Audience.Ai,
    val mentions: List<Mention> = emptyList(),
    val files: List<ChatFile> = emptyList(),
    val replyTo: String? = null,
    val things: List<Thing> = emptyList(),
)

/** What the composer does, for a chat that exists or one the first message makes. */
internal class ComposerActions(
    val send: suspend (Draft) -> Unit,
    val edit: suspend (MessageEnvelope, String) -> Unit,
    val upload: suspend (PickedFile) -> ChatFile,
    val stop: suspend () -> Unit,
)

/**
 * One chat, or ([chatId] null) a new one: the greeting until the first message, which makes the
 * chat ([onCreated]) and sends itself there.
 */
@Composable
private fun Conversation(
    rafiq: Rafiq,
    app: AppInfo?,
    chatId: String?,
    attachments: AttachmentPicker?,
    voice: VoiceRecorder?,
    about: List<Thing>,
    suggestions: List<String>,
    sent: String?,
    onCreated: (String, String) -> Unit,
    onOpenChats: () -> Unit,
    hostsChats: Boolean,
    onNewChat: () -> Unit,
    onClose: (() -> Unit)?,
) {
    val strings = rafiqStrings
    val session = remember(rafiq, chatId) { chatId?.let(rafiq::chat) }
    DisposableEffect(session) {
        session?.start()
        onDispose { session?.close() }
    }
    val state = if (session != null) session.state.collectAsState().value else NEW_CHAT
    val viewer = app?.subject
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val act: (suspend () -> Unit) -> Unit = { block ->
        scope.launch { runCatching { block() }.onFailure { snackbar.showSnackbar(strings.failure(it)) } }
    }
    var replyTo by remember(chatId) { mutableStateOf<MessageEnvelope?>(null) }
    var editing by remember(chatId) { mutableStateOf<MessageEnvelope?>(null) }
    // The chat a new chat's first upload made, before its first message.
    var made by remember(chatId) { mutableStateOf<String?>(null) }
    val name = assistantName(app, LocalDesign.current)
    // The suggestions step aside once the person writes their own words.
    var typing by remember(chatId) { mutableStateOf(false) }
    // The viewer's message on its way: shown at once, until the server has it.
    var pending by remember(chatId) { mutableStateOf<String?>(null) }
    // Words Escape took back from the chat, for the composer to hold again.
    var putBack by remember(chatId) { mutableStateOf<String?>(null) }
    // The assistant apps' keys (432): Escape stops the viewer's run and takes back the message it
    // answers; Up in an empty composer edits their last message.
    val escape: () -> Boolean = escape@{
        val run = state.activeRun?.takeIf { viewer != null && it.startedBy == viewer }
        if (session == null || run == null) return@escape false
        val live = state.messages.filter { !it.superseded }
        val at = live.indexOfLast { it.message.author.type == AuthorType.Human && it.message.author.id == viewer }
        val mine = live.getOrNull(at)
        val alone = mine != null && live.drop(at + 1).all { it.runId != null && it.runId == mine.runId }
        act {
            if (mine != null && alone) {
                session.unsend(mine.message.id)
                putBack = mine.message.text
            } else {
                session.stop()
            }
        }
        true
    }
    val editLast: () -> Boolean = {
        val last = state.messages.lastOrNull { canEdit(it, viewer) && it.message.text.isNotBlank() }
        if (last != null) {
            editing = last
            replyTo = null
        }
        last != null
    }
    LaunchedEffect(state.lastSeq, state.loaded) { if (session != null && state.loaded) runCatching { session.markRead() } }
    suspend fun ensure(): String = chatId ?: made ?: rafiq.api.createChat(language = rafiq.language).chat.id.also { made = it }
    val actions = ComposerActions(
        send = { draft ->
            if (session != null) {
                session.send(draft.text, draft.audience, draft.mentions, draft.files.map { it.id }, draft.replyTo, things = draft.things)
            } else {
                val id = ensure()
                val things = draft.things.map { ThingRef(it.uri, it.title) }
                rafiq.api.send(id, OutgoingMessage(draft.text, draft.audience, draft.mentions, draft.files.map { it.id }, draft.replyTo, things = things))
                onCreated(id, draft.text)
            }
        },
        edit = { envelope, text -> session?.edit(envelope.message.id, text, rerun = envelope.message.audience == Audience.Ai) },
        upload = { picked ->
            session?.upload(picked.name, picked.contentType, picked.bytes, picked.durationMillis)
                ?: rafiq.api.upload(ensure(), picked.name, picked.contentType, picked.bytes, picked.durationMillis)
        },
        stop = { session?.stop() },
    )

    // What the design puts on this screen, in its order; every chat has these until a design says.
    val frame = chatFrame(LocalDesign.current)
    val header = frame.firstOrNull { it.type == "chat_header" }
    val composerNode = frame.firstOrNull { it.type == "composer" }
    Scaffold(
        topBar = {
            if (header != null) {
                Bar(
                    state.chat?.title?.ifBlank { null } ?: name,
                    null,
                    onOpenChats,
                    if (hostsChats) strings.back else strings.openChats,
                    if (hostsChats) RafiqIcons.Back else RafiqIcons.Chats,
                    if (hostsChats) "bar-back" else "open-chats",
                ) {
                    if (session != null) ShareSwitch(state, viewer) { visibility -> act { session.setVisibility(visibility) } }
                    BarIcon(RafiqIcons.NewChat, strings.newChat, onNewChat, Modifier.testTag("new-chat"))
                    if (onClose != null) BarIcon(RafiqIcons.Close, strings.close, onClose, Modifier.testTag("close"))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        // The keyboard pushes the composer up; the host already kept clear what it draws below.
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (state.connection == Connection.Offline && session != null) {
                Text(
                    strings.offline,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp, 4.dp),
                )
            }
            for (region in frame) {
                when (region.type) {
                    "chat_log" -> Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            !state.loaded && sent != null -> Pending(sent)

                            !state.loaded -> SkeletonChat()

                            state.messages.isEmpty() && pending != null -> Pending(pending.orEmpty())

                            state.messages.isEmpty() -> Greeting(
                                rafiq,
                                name,
                                suggestions.takeUnless { typing }.orEmpty(),
                                onSuggestion = { text -> act { actions.send(Draft(text)) } },
                            )

                            session != null -> Messages(state, app, viewer, session, rafiq, name, pending, act, onReply = {
                                replyTo = it
                                editing = null
                            }, onEdit = {
                                editing = it
                                replyTo = null
                            }, snackbar = snackbar, scope = scope)
                        }
                    }

                    "run_status" -> TypingLine(state.typing)

                    "composer" -> Composer(
                        state = state,
                        app = app,
                        rafiq = rafiq,
                        chatKey = chatId,
                        about = about,
                        attachments = attachments.takeIf { composerNode?.on("attach") != false },
                        voice = voice.takeIf { composerNode?.on("voice") != false },
                        replyTo = replyTo,
                        editing = editing,
                        assistant = name,
                        actions = actions,
                        onTyping = { typing = it },
                        onWrite = { session?.typing() },
                        putBack = putBack,
                        onPutBack = { putBack = null },
                        onEscape = escape,
                        onEditLast = editLast,
                        onSending = { pending = it },
                        onDone = {
                            replyTo = null
                            editing = null
                        },
                        act = act,
                    )
                }
            }
        }
    }
}

/** The regions of the chat's screen, in the design's order. */
private val PLAIN_FRAME = listOf("chat_header", "chat_log", "run_status", "composer").map { ScreenNode(it, it) }
private val CONVERSATION = setOf("chat_header", "chat_log", "run_status", "composer")

internal fun chatFrame(bundle: Bundle): List<ScreenNode> {
    val regions = bundle.screen()?.root?.flattened()?.filter { it.type in CONVERSATION }.orEmpty()
    return regions.ifEmpty { PLAIN_FRAME }
}

/** How many of the client's people the `@` list reads. */
private const val PEOPLE_LIMIT = 100

/** Whether a chat is shared: the team's, or more people than the one writing. */
internal fun ChatState.shared(): Boolean = chat?.visibility == Visibility.Team || members.size > 1

/**
 * The owner's Private / Team switch in the bar: Team opens the chat to everyone of the client.
 * Anyone else sees "Team" when it is the team's, and nothing when it is private.
 */
@Composable
private fun ShareSwitch(state: ChatState, viewer: String?, onPick: (Visibility) -> Unit) {
    val strings = rafiqStrings
    val now = state.chat?.visibility ?: return
    val owner = viewer != null && state.members.any { it.subject == viewer && it.role == MemberRole.Owner }
    if (!owner) {
        if (now == Visibility.Team) {
            Text(
                strings.shareTeam,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp).testTag("share-team-tag"),
            )
        }
        return
    }
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).semantics { contentDescription = strings.shareLabel },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((value, label) in listOf(Visibility.Private to strings.sharePrivate, Visibility.Team to strings.shareTeam)) {
            val on = now == value
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(enabled = !on) { onPick(value) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("share-${value.name.lowercase()}"),
            )
        }
    }
}

/** A new chat's state: read, and empty. */
private val NEW_CHAT = ChatState(loaded = true, connection = Connection.Live)

/** The new chat's first message, while the chat it made is read. */
@Composable
private fun Pending(text: String) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Capped(end = true) { cap -> MineBubble(Modifier.widthIn(max = cap)) { Text(text, style = MaterialTheme.typography.bodyLarge) } }
        ThinkingSkeleton(rafiqStrings.thinking)
    }
}

/** The empty chat: the assistant's logo and name, a greeting, and the host's suggestions as cards. */
@Composable
private fun Greeting(rafiq: Rafiq, name: String, suggestions: List<String>, onSuggestion: (String) -> Unit) {
    val strings = rafiqStrings
    Column(Modifier.fillMaxSize().testTag("greeting")) {
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val logo = logoOf(rafiq)
            if (logo != null) AsyncImage(logo, null, Modifier.size(48.dp).clip(CircleShape))
            Spacer(Modifier.size(12.dp))
            Text(name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.size(6.dp))
            Text(
                strings.greeting,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                suggestions.forEachIndexed { i, text ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(16.dp)).clickable { onSuggestion(text) }.testTag("suggestion-$i"),
                    ) {
                        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(14.dp, 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Messages(
    state: ChatState,
    app: AppInfo?,
    viewer: String?,
    session: ChatSession,
    rafiq: Rafiq,
    assistant: String,
    pending: String?,
    act: (suspend () -> Unit) -> Unit,
    onReply: (MessageEnvelope) -> Unit,
    onEdit: (MessageEnvelope) -> Unit,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
) {
    val strings = rafiqStrings
    val list = rememberLazyListState()
    val byId = state.messages.associateBy { it.message.id }
    // A message set aside (an answer asked again, a card a newer one replaced, a message taken
    // back: 432) is history the person doesn't need: one answer and one open card show.
    val shownMessages = state.messages.filter { !it.superseded }
    val groups = lastWaiting(groupsOf(shownMessages, state.turns), state.run, viewer)
    val active = state.activeRun
    // Only the newest answer carries its actions under it; any other opens its menu on a long press.
    val latest = state.messages.lastOrNull { it.message.author.type == AuthorType.Assistant && !it.superseded }?.message?.id
    // While the run works the bottom of the chat says so, wherever its box is (432: a box above
    // the person's newest message left them with no sign of work); the viewer's own card waiting
    // on them is the chat's last word, so nothing is drawn under it.
    val showRun = state.run?.let { showsRunLine(it, viewer) || (it.status.active && state.queued > 0) } == true
    // Drawn from the bottom up (row 0 is the newest), so a chat opens at its last message with no
    // scroll, and a page of older messages lands above what the person reads without moving it.
    // A row added under the bottom one is scrolled to when the person was at the bottom; their own
    // message on its way always is.
    val newest = state.messages.lastOrNull()?.message?.id
    LaunchedEffect(newest, groups.size, showRun) {
        if (list.firstVisibleItemIndex <= BOTTOM_ROWS) list.scrollToItem(0)
    }
    LaunchedEffect(pending) { if (pending != null) list.scrollToItem(0) }
    // Near the top, the page before it.
    LaunchedEffect(list, session) {
        snapshotFlow { list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: -1) to totalItemsCount } }
            .collect { (top, total) -> if (top >= 0 && top >= total - OLDER_AHEAD) runCatching { session.loadOlder() } }
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag("messages"),
        state = list,
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.Bottom),
    ) {
        if (showRun) item(key = "run") { RunLine(state, viewer) }
        if (pending != null) item(key = "pending") { PendingMine(pending) }
        items(groups.asReversed(), key = { it.key }) { group ->
            val envelope = group.last
            val message = envelope.message
            val mine = message.author.type == AuthorType.Human && message.author.id == viewer
            val author = when {
                mine -> strings.you
                message.author.type == AuthorType.Assistant -> assistant
                else -> message.author.name ?: state.members.firstOrNull { it.subject == message.author.id }?.name ?: ""
            }
            val writing = active != null && group.first.runId == active.id && group.working
            MessageRow(
                group = group,
                author = author,
                mine = mine,
                // A person's own messages carry their name too once the chat is shared.
                named = !mine || state.shared(),
                quoted = group.first.message.replyTo?.let(byId::get),
                latest = message.id == latest && !writing,
                context = { each ->
                    PartContext(
                        messageId = each.message.id,
                        run = state.run,
                        viewer = viewer,
                        resolve = rafiq.api::resolveUrl,
                        answer = { partId, value -> act { session.answer(each.message.id, partId, value) } },
                        actionable = each.actionable,
                        seen = rafiq.design::seen,
                        answering = { partId, value, settled ->
                            scope.launch {
                                runCatching { session.answer(each.message.id, partId, value) }
                                    .onSuccess { settled(true) }
                                    .onFailure {
                                        settled(false)
                                        snackbar.showSnackbar(strings.failure(it))
                                    }
                            }
                        },
                    )
                },
                canEdit = canEdit(envelope, viewer),
                canRegenerate = canRegenerate(envelope, state.messages, state.run),
                canTeach = app?.can(Scopes.KNOWLEDGE_WRITE) == true && !envelope.superseded,
                onReply = { onReply(envelope) },
                onEdit = { onEdit(envelope) },
                onRegenerate = { act { session.regenerate(message.id) } },
                rated = state.rated[message.id],
                onRate = { value ->
                    scope.launch {
                        runCatching { session.rate(message.id, value) }
                            .onFailure { snackbar.showSnackbar(strings.failure(it)) }
                    }
                },
                onTeach = {
                    scope.launch {
                        runCatching { session.teach(message.id) }
                            .onSuccess { snackbar.showSnackbar(strings.taught) }
                            .onFailure { snackbar.showSnackbar(strings.failure(it)) }
                    }
                },
            )
        }
        if (state.loadingOlder) {
            item(key = "older") { SkeletonLine(0.6f) }
        }
    }
}

/** The rows under the newest message (the run's line, the message on its way) and the newest itself. */
private const val BOTTOM_ROWS = 2

/** How close to the oldest row the page before it is read. */
private const val OLDER_AHEAD = 5

/** The viewer's message on its way: shown at once, quiet until the server has it. */
@Composable
private fun PendingMine(text: String) {
    Column(Modifier.fillMaxWidth().testTag("pending"), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Capped(end = true) { cap -> MineBubble(Modifier.widthIn(max = cap).alpha(PENDING_ALPHA)) { Text(text, style = MaterialTheme.typography.bodyLarge) } }
        Text(rafiqStrings.sending, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

private const val PENDING_ALPHA = 0.6f

/** How the design dresses a region of the chat, in the mode the screen is in. */
@Composable
private fun regionLook(type: String): RegionLook {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return LocalDesign.current.region(type, if (dark) Mode.Dark else Mode.Light)
}

/** The viewer's own words: a soft bubble at the end side. */
@Composable
private fun MineBubble(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val look = regionLook("message_user")
    Surface(
        color = look.color("background") ?: MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = look.color("foreground") ?: MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape((look.length("radius") ?: 22f).dp),
        modifier = modifier,
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { content() }
    }
}

/**
 * One message, or the assistant's messages of one run as one: its work in a small box at the top,
 * then its answer as plain text the screen's full width, with its actions under it once. The
 * viewer's is a bubble at the end side, a teammate's one at the start side with their name; the
 * system's is a quiet centred line. A long press on a bubble opens its menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    group: MessageGroup,
    author: String,
    mine: Boolean,
    /** The writer's name shows over a person's message. */
    named: Boolean,
    quoted: MessageEnvelope?,
    /** The newest answer, written: its actions show under it. */
    latest: Boolean,
    /** What each message's parts answer with. */
    context: (MessageEnvelope) -> PartContext,
    canEdit: Boolean,
    canRegenerate: Boolean,
    canTeach: Boolean,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onTeach: () -> Unit,
    /** The viewer's rating of this answer (`up`, `down`), and how they change it (null: none). */
    rated: String? = null,
    onRate: (String?) -> Unit = {},
) {
    val strings = rafiqStrings
    val envelope = group.last
    val message = envelope.message
    val system = message.author.type == AuthorType.System
    val assistant = message.author.type == AuthorType.Assistant
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val copying = rememberCoroutineScope()
    // An answer's words as written: the markdown, which pastes as well as it reads.
    val answerWords = group.envelopes.flatMap { each ->
        each.message.parts.filterIsInstance<TextPart>().filter { !group.hides(each.message.id, it.id) }
    }.joinToString("\n") { it.markdown }.trim()
    val copyAnswer: (() -> Unit)? = if (assistant && answerWords.isNotEmpty()) {
        { copying.launch { runCatching { clipboard.setClipEntry(plainText(answerWords)) } } }
    } else {
        null
    }
    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (quoted != null) {
                Text(
                    "↩ " + quoted.message.text.ifBlank { "…" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            group.turn?.view?.let { key("activity") { ActivityBox(it) } }
            // A person's words are their words: drawn as text that wraps to its own width, not as
            // a full-width view, so a short message makes a short bubble (432).
            GroupParts(group, context, plain = message.author.type == AuthorType.Human)
            val things = group.envelopes.flatMap { it.things }.distinctBy { it.uri }
            if (things.isNotEmpty()) PointedLine(things)
        }
    }
    val notes = buildList {
        if (message.author.type == AuthorType.Human && message.audience == Audience.Team) add(strings.toTeam)
        if (message.editedAt != null) add(strings.edited)
        if (envelope.superseded) add(strings.replaced)
    }
    val canMenu = !envelope.superseded && !system
    Column(
        Modifier.fillMaxWidth().alpha(if (envelope.superseded) 0.5f else 1f).testTag("message-${message.id}"),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            system -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { body() }
            }

            assistant -> Box(Modifier.fillMaxWidth()) {
                // A long press without a click's semantics: the answer's parts keep their own.
                val press = if (canMenu) {
                    Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { menu = true }) }
                        .semantics {
                            onLongClick(strings.more) {
                                menu = true
                                true
                            }
                        }
                } else {
                    Modifier
                }
                Box(Modifier.fillMaxWidth().then(press)) { body() }
                if (!latest) MessageMenu(menu, { menu = false }, canEdit, canRegenerate, canTeach, onReply, onEdit, onRegenerate, onTeach, copyAnswer)
            }

            else -> {
                if (named && author.isNotEmpty()) {
                    Text(
                        author,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp).testTag("author-${message.id}"),
                    )
                }
                Capped(end = mine) { cap ->
                    Box {
                        val press = if (canMenu) {
                            Modifier.widthIn(max = cap).clip(RoundedCornerShape(22.dp)).combinedClickable(onClick = {}, onLongClick = { menu = true })
                        } else {
                            Modifier.widthIn(max = cap)
                        }
                        if (mine) {
                            MineBubble(press) { body() }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(22.dp),
                                modifier = press,
                            ) { Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { body() } }
                        }
                        MessageMenu(menu, { menu = false }, canEdit, canRegenerate, canTeach, onReply, onEdit, onRegenerate, onTeach)
                    }
                }
            }
        }
        val actions = assistant && canMenu && latest
        if (notes.isNotEmpty() || actions) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (notes.isNotEmpty()) {
                    Text(
                        notes.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                if (actions) {
                    if (copyAnswer != null) SmallIcon(RafiqIcons.Copy, strings.copy, copyAnswer, Modifier.testTag("copy-answer"))
                    if (copyAnswer != null) {
                        SmallIcon(
                            RafiqIcons.ThumbUp,
                            strings.goodAnswer,
                            { onRate(if (rated == "up") null else "up") },
                            Modifier.testTag("rate-up"),
                            on = rated == "up",
                        )
                        SmallIcon(
                            RafiqIcons.ThumbDown,
                            strings.badAnswer,
                            { onRate(if (rated == "down") null else "down") },
                            Modifier.testTag("rate-down"),
                            on = rated == "down",
                        )
                    }
                    if (canRegenerate) SmallIcon(RafiqIcons.Regenerate, strings.regenerate, onRegenerate, Modifier.testTag("regenerate"))
                    Box {
                        SmallIcon(RafiqIcons.More, strings.more, { menu = true }, Modifier.testTag("message-menu"))
                        MessageMenu(menu, { menu = false }, canEdit, canRegenerate, canTeach, onReply, onEdit, onRegenerate, onTeach, copyAnswer)
                    }
                }
            }
        }
    }
}

/**
 * A group's parts, each with its own message's context, in order: all but those its box shows
 * (its steps, its plan, its words on the way).
 */
@Composable
private fun GroupParts(group: MessageGroup, context: (MessageEnvelope) -> PartContext, plain: Boolean = false) {
    val link = MaterialTheme.colorScheme.primary
    group.envelopes.forEach { each ->
        val parts = each.message.parts.filter { !group.hides(each.message.id, it.id) }
        if (parts.isNotEmpty()) {
            val partContext = context(each)
            parts.forEach { part ->
                key(each.message.id + "/" + part.id) {
                    if (plain && part is TextPart) {
                        Text(inline(part.markdown, link), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("part-${part.id}"))
                    } else {
                        PartView(part, partContext)
                    }
                }
            }
        }
    }
}

/** How wide a bubble may grow: most of the row, never the whole of it. */
@Composable
private fun Capped(end: Boolean, content: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
        content(minOf(maxWidth * BUBBLE_SHARE, BUBBLE_MAX))
    }
}

private const val BUBBLE_SHARE = 0.8f
private val BUBBLE_MAX = 520.dp

@Composable
private fun SmallIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A toggle that is on (a rating given): drawn in the primary colour, read as selected. */
    on: Boolean? = null,
) {
    val tint = if (on == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val state = if (on == null) modifier else modifier.semantics { selected = on }
    IconButton(onClick = onClick, modifier = state.size(36.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MessageMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    canEdit: Boolean,
    canRegenerate: Boolean,
    canTeach: Boolean,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onTeach: () -> Unit,
    onCopy: (() -> Unit)? = null,
) {
    val strings = rafiqStrings
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        if (onCopy != null) {
            DropdownMenuItem(text = { Text(strings.copy) }, onClick = {
                onDismiss()
                onCopy()
            }, modifier = Modifier.testTag("menu-copy"))
        }
        DropdownMenuItem(text = { Text(strings.reply) }, onClick = {
            onDismiss()
            onReply()
        }, modifier = Modifier.testTag("menu-reply"))
        if (canEdit) {
            DropdownMenuItem(text = { Text(strings.edit) }, onClick = {
                onDismiss()
                onEdit()
            }, modifier = Modifier.testTag("menu-edit"))
        }
        if (canRegenerate) {
            DropdownMenuItem(text = { Text(strings.regenerate) }, onClick = {
                onDismiss()
                onRegenerate()
            })
        }
        if (canTeach) {
            DropdownMenuItem(text = { Text(strings.teach) }, onClick = {
                onDismiss()
                onTeach()
            }, modifier = Modifier.testTag("menu-teach"))
        }
    }
}

/**
 * Whether the run's line shows under the newest message: while it works (always: 432), when it
 * failed, and while it waits on someone else. The viewer's own wait is their card, which is last.
 */
internal fun showsRunLine(run: Run, viewer: String?): Boolean = when (run.status) {
    RunStatus.Running, RunStatus.Queued, RunStatus.Failed -> true
    RunStatus.Waiting -> run.waiting?.on != WaitingOn.Client && !(viewer != null && run.startedBy == viewer)
    else -> false
}

/**
 * [groups] with the one holding the card the viewer's run waits on moved last (432): a teammate's
 * message or a job's note that came after it goes above it, so the chat ends on what to answer.
 */
internal fun lastWaiting(groups: List<MessageGroup>, run: Run?, viewer: String?): List<MessageGroup> {
    val waiting = run?.waiting?.messageId?.takeIf { run.status == RunStatus.Waiting && viewer != null && run.startedBy == viewer } ?: return groups
    val at = groups.indexOfFirst { group -> group.envelopes.any { it.message.id == waiting } }
    if (at < 0 || at == groups.lastIndex) return groups
    return groups.toMutableList().apply { add(removeAt(at)) }
}

/**
 * The run, under the newest message: what it is doing (in shimmering words), what it waits for,
 * how many wait behind it, why it failed.
 */
@Composable
private fun RunLine(state: ChatState, viewer: String?) {
    val strings = rafiqStrings
    val run = state.run ?: return
    val mine = viewer != null && run.startedBy == viewer
    val text = when {
        run.status == RunStatus.Failed -> run.error ?: strings.runFailed
        run.status == RunStatus.Waiting && run.waiting?.on != WaitingOn.Client -> if (mine) strings.waitingForYou else strings.waitingForOther
        else -> run.step ?: strings.thinking
    }
    Column(Modifier.fillMaxWidth().testTag("run-bar"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (run.status == RunStatus.Running || run.status == RunStatus.Queued) {
            ThinkingSkeleton(text)
        } else {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (run.status == RunStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.queued > 0) Text(strings.queued(state.queued), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The composer, as in the Claude app: a rounded field over the screen's bottom, its words on top
 * and its tools under them (attach and who it goes to at the start, send at the end; Stop while
 * the viewer's run works and nothing is written). Typing `@` opens the list of people and things
 * over it, narrowed by the words after it; a pick goes into the text, highlighted.
 */
@Composable
private fun Composer(
    state: ChatState,
    app: AppInfo?,
    rafiq: Rafiq,
    chatKey: String?,
    about: List<Thing>,
    attachments: AttachmentPicker?,
    voice: VoiceRecorder?,
    replyTo: MessageEnvelope?,
    editing: MessageEnvelope?,
    assistant: String,
    actions: ComposerActions,
    onTyping: (Boolean) -> Unit,
    /** The words changed and aren't empty: the others see the viewer writing. */
    onWrite: () -> Unit,
    /** Words Escape took back, for the composer to hold again when it is empty. */
    putBack: String?,
    onPutBack: () -> Unit,
    /** Escape: true when it stopped something. */
    onEscape: () -> Boolean,
    /** Up in an empty composer: true when a message is now being edited. */
    onEditLast: () -> Boolean,
    /** The message on its way, or null once it is sent or failed. */
    onSending: (String?) -> Unit,
    onDone: () -> Unit,
    act: (suspend () -> Unit) -> Unit,
) {
    val strings = rafiqStrings
    var value by remember(chatKey) { mutableStateOf(TextFieldValue("")) }
    val empty = value.text.isEmpty()
    LaunchedEffect(empty) { onTyping(!empty) }
    var audience by remember(chatKey) { mutableStateOf(Audience.Ai) }
    val picks = remember(chatKey) { mutableStateListOf<Pick>() }
    val files = remember(chatKey) { mutableStateListOf<ChatFile>() }
    val pointed = remember(chatKey) { mutableStateListOf<Thing>().apply { addAll(about.take(MAX_POINTED)) } }
    var sending by remember { mutableStateOf(false) }
    var recording by remember(chatKey) { mutableStateOf<Int?>(null) } // the seconds so far
    var hearing by remember(chatKey) { mutableStateOf(false) }
    var micRefused by remember(chatKey) { mutableStateOf(false) }
    val sendRecording: () -> Unit = {
        recording = null
        hearing = true
        act {
            try {
                val note = voice?.stop() ?: return@act
                val uploaded = actions.upload(note)
                actions.send(Draft(text = "", audience = audience, files = listOf(uploaded), replyTo = replyTo?.message?.id))
                onDone()
            } finally {
                hearing = false
            }
        }
    }
    LaunchedEffect(recording != null) {
        while (recording != null) {
            delay(1_000)
            val seconds = (recording ?: break) + 1
            recording = seconds
            if (seconds >= MAX_VOICE_SECONDS) sendRecording()
        }
    }
    LaunchedEffect(editing) { editing?.let { value = TextFieldValue(it.message.text, TextRange(it.message.text.length)) } }
    LaunchedEffect(putBack) {
        val words = putBack ?: return@LaunchedEffect
        if (value.text.isEmpty()) value = TextFieldValue(words, TextRange(words.length))
        onPutBack()
    }

    // The client's people: one outside a private chat is let in by the mention, from that message.
    var team by remember(rafiq) { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(rafiq) { team = runCatching { rafiq.api.people(limit = PEOPLE_LIMIT) }.getOrDefault(emptyList()) }
    val people = buildList {
        add(Pick(assistant, Mention(MentionKind.Ai)))
        val inside = state.members.map { it.subject }.toSet()
        state.members.filter { it.subject != app?.subject }.forEach {
            add(Pick(it.name.ifBlank { it.subject }, Mention(MentionKind.Person, it.subject)))
        }
        val note = if (state.chat?.visibility == Visibility.Team) "" else strings.mentionInvite
        team.filter { it.subject != app?.subject && it.subject !in inside }.forEach {
            add(Pick(it.name.ifBlank { it.subject }, Mention(MentionKind.Person, it.subject), note = note))
        }
    }
    val query = mentionQuery(value, picks.map { it.label }).takeIf { editing == null }
    val run = state.activeRun
    val stoppable = run != null && app?.subject != null && run.startedBy == app.subject

    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 2.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (query != null) {
            // Measured after the field: it shrinks to the room left, and the field never does.
            MentionList(rafiq, query.second, people, onPick = { pick ->
                value = inserted(value, query, pick.label)
                if (picks.none { it.key == pick.key }) picks.add(pick)
            }, modifier = Modifier.weight(1f, fill = false))
        }
        val banner = editing?.let { strings.editing } ?: replyTo?.let { strings.replyingTo + ": " + it.message.text }
        if (banner != null) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(banner, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (editing != null) value = TextFieldValue("")
                    onDone()
                }) { Text(strings.cancel) }
            }
        }
        val look = regionLook("composer")
        Surface(
            shape = RoundedCornerShape((look.length("radius") ?: 26f).dp),
            color = look.color("background") ?: MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = look.color("foreground") ?: MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().testTag("composer-box"),
        ) {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
                if (pointed.isNotEmpty() || files.isNotEmpty()) {
                    val tagged = if (pointed.isNotEmpty()) Modifier.testTag("pointed") else Modifier
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()).then(tagged),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        pointed.forEach { thing -> PointedChip(thing) { pointed.remove(thing) } }
                        files.forEach { file -> FileChip(file.name) { files.remove(file) } }
                    }
                }
                val hint = if (run != null && value.text.isEmpty()) strings.writing else strings.messageHint
                val primary = MaterialTheme.colorScheme.primary
                val labels = picks.map { it.label }
                BasicTextField(
                    value = value,
                    onValueChange = {
                        if (it.text != value.text && it.text.isNotBlank() && editing == null) onWrite()
                        value = it
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(primary),
                    visualTransformation = remember(labels, primary) { MentionHighlight(labels, primary) },
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp).testTag("composer")
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || query != null) return@onPreviewKeyEvent false
                            when {
                                event.key == Key.Escape && editing != null -> {
                                    value = TextFieldValue("")
                                    onDone()
                                    true
                                }

                                event.key == Key.Escape -> onEscape()

                                event.key == Key.DirectionUp && value.text.isEmpty() && !event.isShiftPressed -> onEditLast()

                                else -> false
                            }
                        },
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (value.text.isEmpty()) {
                                Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            field()
                        }
                    },
                )
                if (micRefused) {
                    Text(strings.micDenied, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (attachments != null && editing == null) {
                        IconButton(onClick = {
                            act {
                                val picked = attachments.pick() ?: return@act
                                files.add(actions.upload(picked))
                            }
                        }, modifier = Modifier.size(40.dp).testTag("attach")) {
                            Icon(RafiqIcons.Plus, strings.attach, Modifier.size(22.dp))
                        }
                    }
                    if (editing == null) Audiences(audience, onPick = { audience = it })
                    Spacer(Modifier.weight(1f))
                    val canSend = !sending && (value.text.isNotBlank() || files.isNotEmpty())
                    val seconds = recording
                    val quiet = value.text.isEmpty() && files.isEmpty() && !stoppable
                    if (seconds != null) {
                        IconButton(onClick = {
                            recording = null
                            voice?.cancel()
                        }, modifier = Modifier.size(40.dp).testTag("cancel-recording")) {
                            Icon(RafiqIcons.Close, strings.cancelRecording, Modifier.size(20.dp))
                        }
                        Text(clock(seconds), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recording"))
                        RoundButton(enabled = true, label = strings.stopRecording, tag = "stop-recording", onClick = sendRecording) {
                            Icon(RafiqIcons.Send, null, Modifier.size(20.dp))
                        }
                    } else if (hearing) {
                        Text(strings.hearing, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("hearing"))
                    } else if (voice != null && editing == null && quiet) {
                        IconButton(onClick = {
                            micRefused = false
                            act {
                                if (voice.start()) recording = 0 else micRefused = true
                            }
                        }, modifier = Modifier.size(40.dp).testTag("record")) {
                            Icon(RafiqIcons.Mic, strings.record, Modifier.size(22.dp))
                        }
                    } else if (stoppable && !canSend) {
                        RoundButton(enabled = true, label = strings.stop, onClick = { act { actions.stop() } }, tag = "stop") {
                            Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.onPrimary, RoundedCornerShape(2.dp)))
                        }
                    } else {
                        RoundButton(enabled = canSend, label = strings.send, tag = "send", onClick = {
                            val text = value.text.trim()
                            val written = picks.filter { "@" + it.label in text }
                            val draft = Draft(
                                text = text,
                                audience = audience,
                                mentions = written.mapNotNull { it.mention }.distinct(),
                                files = files.toList(),
                                replyTo = replyTo?.message?.id,
                                things = (pointed + written.mapNotNull { it.thing }).distinctBy { it.uri }.take(MAX_POINTED),
                            )
                            val edit = editing
                            sending = true
                            // A new message leaves the composer at once, and comes back to it if it fails.
                            val held = Held(value, picks.toList(), files.toList(), pointed.toList())
                            if (edit == null) {
                                value = TextFieldValue("")
                                picks.clear()
                                files.clear()
                                pointed.clear()
                                onSending(text)
                            }
                            act {
                                val sent = runCatching { if (edit != null) actions.edit(edit, text) else actions.send(draft) }
                                sending = false
                                if (edit == null) onSending(null)
                                sent.onSuccess {
                                    if (edit != null) value = TextFieldValue("")
                                    onDone()
                                }.onFailure {
                                    if (edit == null && value.text.isEmpty()) {
                                        value = held.value
                                        picks.addAll(held.picks)
                                        files.addAll(held.files)
                                        pointed.addAll(held.pointed)
                                    }
                                }.getOrThrow()
                            }
                        }) {
                            Icon(RafiqIcons.Send, null, Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/** What the composer held when a message left it: put back if the message fails. */
private class Held(val value: TextFieldValue, val picks: List<Pick>, val files: List<ChatFile>, val pointed: List<Thing>)

/** Who else is writing, in one quiet line over the composer. */
@Composable
private fun TypingLine(people: List<Person>) {
    if (people.isEmpty()) return
    val strings = rafiqStrings
    val names = people.map { it.name.ifBlank { it.subject } }
    val text = when (names.size) {
        1 -> strings.typingOne(names[0])
        2 -> strings.typingTwo(names[0], names[1])
        else -> strings.typingMany
    }
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp).testTag("typing"),
    )
}

/** Who a message goes to: the AI or the team, as two small pills. */
@Composable
private fun Audiences(audience: Audience, onPick: (Audience) -> Unit) {
    val strings = rafiqStrings
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(Audience.Ai to strings.toAi, Audience.Team to strings.toTeam).forEach { (option, label) ->
            val on = option == audience
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { onPick(option) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag(if (option == Audience.Ai) "to-ai" else "to-team"),
            )
        }
    }
}

/** The composer's round button: the primary colour when it can be pressed, quiet when it can't. */
@Composable
private fun RoundButton(enabled: Boolean, label: String, tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Box(
        Modifier.size(36.dp).clip(CircleShape)
            .background(if (enabled) colours.primary else colours.onSurface.copy(alpha = 0.12f))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides if (enabled) colours.onPrimary else colours.onSurface.copy(alpha = 0.38f)) {
            content()
        }
    }
}

/** An attached file in the composer, taken away by a tap. */
@Composable
private fun FileChip(name: String, onRemove: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.clickable(onClick = onRemove),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(max = 160.dp))
            Icon(RafiqIcons.Close, rafiqStrings.cancel, Modifier.padding(start = 4.dp).size(14.dp))
        }
    }
}
