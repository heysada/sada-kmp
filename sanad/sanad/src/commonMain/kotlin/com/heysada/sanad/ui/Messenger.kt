package com.heysada.sanad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.heysada.sanad.AnswerOut
import com.heysada.sanad.Article
import com.heysada.sanad.ArticleCard
import com.heysada.sanad.Attachment
import com.heysada.sanad.Conversation
import com.heysada.sanad.Home
import com.heysada.sanad.Loaded
import com.heysada.sanad.Message
import com.heysada.sanad.MessengerSession
import com.heysada.sanad.SendOutcome
import com.heysada.sanad.Strings
import com.heysada.sanad.SupportLanguage
import com.heysada.sanad.Thread
import com.heysada.sanad.Turn
import com.heysada.sanad.fill
import com.heysada.sanad.instantOf
import com.heysada.sanad.rememberImagePicker
import com.heysada.core.Outcome
import kotlinx.coroutines.launch
import ui.material.designColours
import ui.view.DesignKeeper
import ui.view.Mode
import ui.view.ViewNode

// The messenger (Intercom-like): a home with the team's welcome, the user's conversations live,
// a thread with images, typing and "Seen", the help center, and the contact form that starts a
// conversation. Every colour is the app's design's (`designColours`); Arabic is right to left.

/** Everything the messenger draws with, made by `SupportCore.prepare`. */
public class MessengerOptions(
    public val t: Strings,
    public val language: SupportLanguage,
    public val team: String,
    public val screenshot: ByteArray?,
    public val mode: ScreenshotMode,
    public val offline: Boolean,
    public val contextLine: String,
    public val assistant: Boolean,
    /** The contact form filled from the app's design; null: none to draw. */
    public val form: ViewNode?,
    /** The app's design: what everything draws with, revalidated while it is open. */
    public val design: DesignKeeper,
    public val session: MessengerSession,
    /** Where a path the service sent (an attachment, an avatar) lives. */
    public val resolve: (String) -> String,
    public val onAsk: suspend (question: String, history: List<Turn>) -> AnswerOut,
    public val onSend: suspend (Draft) -> SendOutcome,
)

/** The app's light or dark for the messenger: null follows the system. Set by `setDarkMode`. */
public object SupportLook {
    internal val dark: kotlinx.coroutines.flow.MutableStateFlow<Boolean?> = kotlinx.coroutines.flow.MutableStateFlow(null)

    /** The app switched light or dark (null: the system's): an open messenger redraws at once. */
    public fun setDarkMode(dark: Boolean?) {
        this.dark.value = dark
    }
}

/** Where the messenger opens. */
public sealed class Start {
    public data object Home : Start()

    public data object Conversations : Start()

    public data object Help : Start()

    public data object Contact : Start()

    public data class Conversation(val id: String) : Start()

    public data class Article(val id: String) : Start()
}

private sealed class Screen {
    data object Home : Screen()

    data object Conversations : Screen()

    data class Help(val collection: String? = null, val search: String = "") : Screen()

    data object Contact : Screen()

    data class Thread(val id: String) : Screen()

    data class Article(val id: String) : Screen()
}

private fun Start.screen(): Screen =
    when (this) {
        Start.Home -> Screen.Home
        Start.Conversations -> Screen.Conversations
        Start.Help -> Screen.Help()
        Start.Contact -> Screen.Contact
        is Start.Conversation -> Screen.Thread(id)
        is Start.Article -> Screen.Article(id)
    }

/** The messenger, filling what it is given. [onClose] ends it (the host's surface goes). */
@Composable
public fun Messenger(
    o: MessengerOptions,
    start: Start = Start.Home,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
) {
    DisposableEffect(o.design, o.session) {
        o.design.open()
        o.session.start()
        onDispose {
            o.session.stop()
            o.design.close()
        }
    }
    val design by o.design.state.collectAsState()
    val bundle = design.bundle
    // The app's own light or dark (setDarkMode), else the system's, as it changes.
    val asked by SupportLook.dark.collectAsState()
    val dark = asked ?: isSystemInDarkTheme()
    val dir = if (o.language == SupportLanguage.Ar) LayoutDirection.Rtl else LayoutDirection.Ltr
    val stack = remember { mutableStateListOf(start.screen()) }
    val screen = stack.last()
    fun go(s: Screen) {
        stack += s
    }
    fun tab(s: Screen) {
        stack.clear()
        stack += s
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else onClose()
    }
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        MaterialTheme(colorScheme = if (bundle != null) designColours(bundle, dark) else MaterialTheme.colorScheme) {
            Surface(modifier.fillMaxSize().testTag("support-messenger"), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize()) {
                    TopBar(o, screen, canGoBack = stack.size > 1, onBack = ::back, onClose = onClose)
                    HorizontalDivider()
                    Column(Modifier.weight(1f)) {
                        when (screen) {
                            Screen.Home -> HomeScreen(o, onConversation = { go(Screen.Thread(it)) }, onContact = { go(Screen.Contact) }, onHelp = { c, q -> go(Screen.Help(c, q)) })

                            Screen.Conversations -> ConversationsScreen(o, onOpen = { go(Screen.Thread(it)) }, onContact = { go(Screen.Contact) })

                            is Screen.Help -> HelpScreen(o, screen.collection, screen.search, onArticle = { go(Screen.Article(it)) })

                            is Screen.Article -> ArticleScreen(o, screen.id)

                            is Screen.Thread -> ThreadScreen(o, screen.id)

                            Screen.Contact -> {
                                val form = o.form
                                if (form == null || bundle == null) {
                                    Text(o.t.unreachable, modifier = Modifier.padding(16.dp).testTag("support-unreachable"))
                                } else {
                                    ContactBody(o, form, bundle, if (dark) Mode.Dark else Mode.Light, onClose = ::back)
                                }
                            }
                        }
                    }
                    if (screen.hasTabs(stack.size)) {
                        Tabs(o, screen, onTab = ::tab)
                    }
                }
            }
        }
    }
}

/** The tabs show on the three top screens (the help center only when it was opened as a tab). */
private fun Screen.hasTabs(depth: Int): Boolean = this is Screen.Home || this is Screen.Conversations || (this is Screen.Help && depth == 1)

@Composable
private fun TopBar(
    o: MessengerOptions,
    screen: Screen,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val t = o.t
    val title =
        when (screen) {
            Screen.Home -> o.team
            Screen.Conversations -> t.viewConversations
            is Screen.Help, is Screen.Article -> t.viewArticles
            Screen.Contact -> fill(t.titleTeam, "team" to o.team)
            is Screen.Thread -> o.team
        }
    Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (canGoBack) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("support-back")) { Icon(SanadIcons.Back, contentDescription = t.allConversations) }
        } else {
            Spacer(Modifier.size(12.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onClose, modifier = Modifier.testTag("support-close")) { Icon(SanadIcons.Close, contentDescription = t.close) }
    }
}

@Composable
private fun Tabs(
    o: MessengerOptions,
    screen: Screen,
    onTab: (Screen) -> Unit,
) {
    val unread by o.session.unread.collectAsState()
    NavigationBar {
        NavigationBarItem(
            selected = screen == Screen.Home,
            onClick = { onTab(Screen.Home) },
            icon = { Icon(SanadIcons.Home, contentDescription = null) },
            label = { Text(o.t.views) },
            modifier = Modifier.testTag("support-tab-home"),
        )
        NavigationBarItem(
            selected = screen == Screen.Conversations,
            onClick = { onTab(Screen.Conversations) },
            icon = {
                BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) { Icon(SanadIcons.Chat, contentDescription = null) }
            },
            label = { Text(o.t.viewConversations) },
            modifier = Modifier.testTag("support-tab-conversations").semantics { if (unread > 0) contentDescription = fill(o.t.unread, "n" to "$unread") },
        )
        NavigationBarItem(
            selected = screen is Screen.Help,
            onClick = { onTab(Screen.Help()) },
            icon = { Icon(SanadIcons.Help, contentDescription = null) },
            label = { Text(o.t.viewArticles) },
            modifier = Modifier.testTag("support-tab-help"),
        )
    }
}

@Composable
private fun HomeScreen(
    o: MessengerOptions,
    onConversation: (String) -> Unit,
    onContact: () -> Unit,
    onHelp: (collection: String?, search: String) -> Unit,
) {
    val t = o.t
    LaunchedEffect(Unit) { o.session.loadHome() }
    val loaded by o.session.home.collectAsState()
    var search by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        val home = (loaded as? Loaded.Ready)?.value
        if (home != null && home.teamAvatars.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                home.teamAvatars.take(MAX_AVATARS).forEach { url ->
                    AsyncImage(
                        model = o.resolve(url),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Text(
            home?.greeting?.takeIf { it.isNotBlank() } ?: t.greeting,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.testTag("support-greeting"),
        )
        replyTime(home, o)?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("support-reply-time"))
        }
        if (o.offline) {
            Spacer(Modifier.height(12.dp))
            Note(t.offlineForm)
        }
        home?.recent?.let { recent ->
            Spacer(Modifier.height(16.dp))
            Text(t.continueConversation, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            ConversationRow(o, recent) { onConversation(recent.id) }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onContact, modifier = Modifier.fillMaxWidth().testTag("support-contact")) { Text(t.talkToPerson) }
        Spacer(Modifier.height(16.dp))
        SearchBox(t, search, onSearch = { search = it }, onGo = { onHelp(null, search) })
        val collections = home?.collections.orEmpty()
        if (collections.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            collections.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clickable { onHelp(c.name, "") }.padding(vertical = 12.dp).testTag("support-collection"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(c.name ?: t.allArticles, modifier = Modifier.weight(1f))
                    Text("${c.count}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
}

private const val MAX_AVATARS = 3

private fun replyTime(
    home: Home?,
    o: MessengerOptions,
): String? =
    when (home?.replyTime) {
        "minutes" -> fill(o.t.replyMinutes, "team" to o.team)
        "hours" -> fill(o.t.replyHours, "team" to o.team)
        "day" -> fill(o.t.replyDay, "team" to o.team)
        else -> null
    }

@Composable
private fun SearchBox(
    t: Strings,
    value: String,
    onSearch: (String) -> Unit,
    onGo: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onSearch,
        placeholder = { Text(t.searchArticles) },
        leadingIcon = { Icon(SanadIcons.Search, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onGo() }),
        modifier = Modifier.fillMaxWidth().testTag("support-search"),
    )
}

@Composable
private fun ConversationsScreen(
    o: MessengerOptions,
    onOpen: (String) -> Unit,
    onContact: () -> Unit,
) {
    val t = o.t
    LaunchedEffect(Unit) { o.session.loadConversations() }
    val loaded by o.session.conversations.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (val l = loaded) {
                Loaded.Loading -> Text(t.loading, modifier = Modifier.padding(16.dp))

                Loaded.Failed -> Text(t.conversationsFailed, modifier = Modifier.padding(16.dp).testTag("support-conversations-failed"))

                is Loaded.Ready ->
                    if (l.value.isEmpty()) {
                        Text(t.conversationsNone, modifier = Modifier.padding(16.dp).testTag("support-conversations-none"))
                    } else {
                        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                            items(l.value, key = { it.id }) { c ->
                                ConversationRow(o, c) { onOpen(c.id) }
                                HorizontalDivider()
                            }
                        }
                    }
            }
        }
        Button(onClick = onContact, modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("support-contact")) { Text(t.talkToPerson) }
    }
}

@Composable
private fun ConversationRow(
    o: MessengerOptions,
    c: Conversation,
    onOpen: () -> Unit,
) {
    val t = o.t
    val last = c.lastMessage
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 12.dp).testTag("support-conversation"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (last?.author == "user") t.yourMessage else fill(t.fromTeam, "team" to o.team),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                last?.text?.takeIf { it.isNotBlank() } ?: last?.attachments?.firstOrNull()?.let { fill(t.imageAlt, "name" to (it.name ?: "")) } ?: "",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (c.unread > 0) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(if (c.status == "closed") t.stateClosed else t.stateOpen, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (c.unread > 0) {
            Badge(modifier = Modifier.semantics { contentDescription = fill(t.unread, "n" to "${c.unread}") }) { Text("${c.unread}") }
        }
    }
}

@Composable
private fun ThreadScreen(
    o: MessengerOptions,
    id: String,
) {
    val t = o.t
    val session = o.session
    DisposableEffect(id) {
        session.open(id)
        onDispose { session.close() }
    }
    val loaded by session.thread.collectAsState()
    val scope = rememberCoroutineScope()
    var reply by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pick =
        rememberImagePicker { image ->
            scope.launch {
                sending = true
                problem = null
                if (session.sendImage(image.bytes, image.name, image.contentType, reply)) reply = "" else problem = t.imageFailed
                sending = false
            }
        }
    fun send() {
        if (reply.isBlank() || sending) return
        scope.launch {
            sending = true
            problem = null
            if (session.reply(reply)) reply = "" else problem = t.replyFailed
            sending = false
        }
    }
    when (val l = loaded) {
        null, Loaded.Loading -> Text(t.loading, modifier = Modifier.padding(16.dp))

        Loaded.Failed -> Text(t.conversationFailed, modifier = Modifier.padding(16.dp).testTag("support-thread-failed"))

        is Loaded.Ready -> {
            val thread = l.value
            val list = rememberLazyListState()
            LaunchedEffect(thread.messages.size, thread.typing) {
                if (thread.messages.isNotEmpty()) list.animateScrollToItem(thread.messages.size - 1 + if (thread.typing) 1 else 0)
            }
            Column(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp).testTag("support-thread"), state = list) {
                    items(thread.messages, key = { it.id }) { m -> Bubble(o, m, seen = seenLine(thread, m)) }
                    if (thread.typing) {
                        item(key = "typing") {
                            Text(fill(t.typing, "team" to o.team), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp).testTag("support-typing"))
                        }
                    }
                }
                if (thread.conversation.status == "closed") {
                    Text(t.stateClosed, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp))
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp).testTag("support-reply-error")) }
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = pick,
                        enabled = !sending,
                        modifier = Modifier.testTag("support-attach-image"),
                    ) { Icon(SanadIcons.Image, contentDescription = t.attachImage) }
                    OutlinedTextField(
                        value = reply,
                        onValueChange = {
                            reply = it
                            if (it.isNotBlank()) session.typed()
                        },
                        placeholder = { Text(t.replyPlaceholder) },
                        maxLines = 4,
                        modifier = Modifier.weight(1f).testTag("support-reply"),
                    )
                    IconButton(
                        onClick = ::send,
                        enabled = !sending && reply.isNotBlank(),
                        modifier = Modifier.testTag("support-send"),
                    ) { Icon(SanadIcons.Send, contentDescription = t.send) }
                }
            }
        }
    }
}

/** "Seen" under the user's newest message the team has read. */
private fun seenLine(
    thread: Thread,
    m: Message,
): Boolean {
    val at = instantOf(thread.seenAt) ?: return false
    val newestRead = thread.messages.lastOrNull { it.author == "user" && (instantOf(it.createdAt) ?: return false) <= at } ?: return false
    return newestRead.id == m.id
}

@Composable
private fun Bubble(
    o: MessengerOptions,
    m: Message,
    seen: Boolean,
) {
    val t = o.t
    val mine = m.author == "user"
    val scheme = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (!mine && m.author == "ai") Text(t.aiTag, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .background(if (mine) scheme.primary else scheme.surfaceVariant, RoundedCornerShape(14.dp))
                .padding(10.dp)
                .testTag("support-message"),
        ) {
            m.attachments.forEach { a -> AttachmentImage(o, a) { runCatching { uri.openUri(o.resolve(a.url)) } } }
            if (m.text.isNotBlank()) Text(m.text, color = if (mine) scheme.onPrimary else scheme.onSurface)
        }
        if (seen) Text(t.seen, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.testTag("support-seen"))
    }
}

@Composable
private fun AttachmentImage(
    o: MessengerOptions,
    a: Attachment,
    onOpen: () -> Unit,
) {
    val ratio = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height.toFloat() else 1f
    AsyncImage(
        model = o.resolve(a.url),
        contentDescription = fill(o.t.imageAlt, "name" to (a.name ?: "")),
        contentScale = ContentScale.Fit,
        modifier =
        Modifier
            .widthIn(max = 280.dp)
            .heightIn(max = 280.dp)
            .fillMaxWidth()
            .aspectRatio(ratio.coerceIn(MIN_RATIO, MAX_RATIO))
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .padding(bottom = 4.dp)
            .testTag("support-image"),
    )
}

private const val MIN_RATIO = 0.3f
private const val MAX_RATIO = 4f

@Composable
private fun HelpScreen(
    o: MessengerOptions,
    collection: String?,
    initial: String,
    onArticle: (String) -> Unit,
) {
    val t = o.t
    var search by remember { mutableStateOf(initial) }
    var asked by remember { mutableStateOf(initial) }
    var articles by remember { mutableStateOf<Loaded<List<ArticleCard>>>(Loaded.Loading) }
    LaunchedEffect(collection, asked) {
        articles = Loaded.Loading
        articles =
            when (val r = o.session.articles(asked, collection)) {
                is Outcome.Ok -> Loaded.Ready(r.value)
                is Outcome.Err -> Loaded.Failed
            }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        SearchBox(t, search, onSearch = { search = it }, onGo = { asked = search })
        if (collection != null) {
            Spacer(Modifier.height(8.dp))
            Text(collection, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        when (val l = articles) {
            Loaded.Loading -> Text(t.loading)

            Loaded.Failed -> Text(t.articlesFailed, modifier = Modifier.testTag("support-articles-failed"))

            is Loaded.Ready ->
                if (l.value.isEmpty()) {
                    Text(t.articlesNone, modifier = Modifier.testTag("support-articles-none"))
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(l.value, key = { it.id }) { a ->
                            Column(Modifier.fillMaxWidth().clickable { onArticle(a.id) }.padding(vertical = 12.dp).testTag("support-article-card")) {
                                Text(a.title, fontWeight = FontWeight.SemiBold)
                                if (a.excerpt.isNotBlank()) Text(a.excerpt, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                    }
                }
        }
    }
}

@Composable
private fun ArticleScreen(
    o: MessengerOptions,
    id: String,
) {
    val t = o.t
    val uri = LocalUriHandler.current
    var article by remember(id) { mutableStateOf<Loaded<Article>>(Loaded.Loading) }
    LaunchedEffect(id) {
        article =
            when (val r = o.session.article(id)) {
                is Outcome.Ok -> Loaded.Ready(r.value)
                is Outcome.Err -> Loaded.Failed
            }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        when (val l = article) {
            Loaded.Loading -> Text(t.loading)

            Loaded.Failed -> Text(t.articlesFailed, modifier = Modifier.testTag("support-article-failed"))

            is Loaded.Ready -> {
                Text(l.value.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("support-article-title"))
                Spacer(Modifier.height(12.dp))
                Text(l.value.body, modifier = Modifier.testTag("support-article-body"))
                l.value.url?.let { url ->
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text(t.readOnWeb) }
                }
            }
        }
    }
}

@Composable
internal fun Note(text: String) {
    Text(
        text,
        modifier =
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("support-offline"),
    )
}
