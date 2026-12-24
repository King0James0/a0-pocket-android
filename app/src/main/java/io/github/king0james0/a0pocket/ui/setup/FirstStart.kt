package io.github.king0james0.a0pocket.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.king0james0.a0pocket.python.PythonRuntime
import io.github.king0james0.a0pocket.ui.components.LargeTitle
import io.github.king0james0.a0pocket.ui.components.PocketButton
import io.github.king0james0.a0pocket.ui.components.PocketCard
import io.github.king0james0.a0pocket.ui.theme.LocalPocket
import io.github.king0james0.a0pocket.ui.theme.PocketSize
import io.github.king0james0.a0pocket.ui.theme.PocketTheme

/**
 * L4 and L11: the first-start texts, word for word as James approved them (2026-12-20; T1 for 0.3.1, 2026-12-21; for 0.3.2, 2026-12-22).
 * A change to the agreement raises [VERSION], and the app asks again.
 */
object FirstStartText {
    const val VERSION = 4                                   // 4: in point 2 it is the agent, not only a command (James, 2026-12-22: "A")
    const val LITE = "A0 Lite, on this phone"
    const val LITE_LINE = "The agent runs on your phone. You bring a model: an API key, your ChatGPT plan, your own model server, " +
        "or a small model that runs on this phone."
    const val SERVER = "Agent Zero, on your server"
    const val SERVER_LINE = "The agent runs on your own Agent Zero server. This phone is the remote control."
    const val BOTH = "You can set up both later, in Settings."

    val ABOUT_LITE = listOf(
        "What it is." to "A0 Lite is a small open-source agent made by the Agent Zero team. A0 Pocket runs it inside this app. " +
            "A0 Pocket is an unofficial app and is not made by the Agent Zero team.",
        "How it works." to "You write a message. The app sends it to the model you chose. The model answers. " +
            "The model can also ask to run a command on this phone. The app shows you each command, and by default it waits for your OK.",
        // T1 for 0.3.2 (James, 2026-12-22: "tesxt ok"); no price in any text, for "prices change too much"
        "What it can do on a phone." to "It can chat, write and plan. You can give it photos, videos, voice notes and files. It " +
            "reads PDF, Word, Excel and PowerPoint files. It can show you the pictures and files that it makes. It can search the " +
            "web, read web pages and list its sources. It can remember things about you for later chats. It can make pictures if you " +
            "add a picture key. It can give parts of a long job to helper agents. It can run commands in the app's own folder: make " +
            "and read files, use the small set of tools that Android has, and run Python.",
        "What it cannot do on a phone." to "Android's command line is small. There is no package installer, no git and no compiler, " +
            "and Python has only its standard parts. It cannot see other apps' data. It cannot log in to websites, click buttons or " +
            "fill in forms. It cannot do everything the same agent can do on a computer. Not every model can see pictures; the app " +
            "tells you when yours cannot.",
        "What leaves your phone." to "Your messages, the pictures and files you add, and the output of commands go to the model " +
            "provider you chose (for example Anthropic, OpenAI, Google, xAI, or your own server). What A0 Lite remembers about you " +
            "goes to that provider with every chat. With Claude, OpenAI, a ChatGPT plan or Gemini, a web search runs at that " +
            "provider. With any other model, your question goes to DuckDuckGo, Bing, Brave or Yahoo. A website that A0 Lite reads " +
            "sees a visit from your phone. A picture request goes to the picture company you chose. " +
            "A voice note goes to Gemini as sound, or to OpenAI to be written out if you use an OpenAI API key. With any " +
            "other model, your phone's own speech service writes it out; on some phones that service sends the sound to its maker, " +
            "often Google. With a model on this phone, your messages stay on the phone, but web searches and web pages still use " +
            "the internet. A command can also reach a website. The app shows you each command first, unless you turned on " +
            "Unrestricted. Nothing goes to the maker of A0 Pocket. There is no telemetry.",
        "What it costs." to "An API key spends real money at your provider. The app shows the tokens used. Your provider's bill is " +
            "the truth. A ChatGPT plan adds no bill: what A0 Lite does counts against your plan's usage limits. " +
            "Web searches at a provider and written-out voice notes can cost extra; your provider's own page has the prices. A made " +
            "picture costs money at your picture company; the app asks you first. Helper agents use more tokens. A model on this " +
            "phone costs nothing.",
    )

    val ABOUT_SERVER = listOf(
        "What it is." to "Agent Zero is an open-source agent that runs on a computer or server that you control. A0 Pocket is an " +
            "unofficial app for it and is not made by the Agent Zero team.",
        "How it works." to "You install the A0 Pocket plugin in your Agent Zero. You pair this phone with a QR code or a short code. " +
            "After that, this app shows your chats, tasks and files, and sends your messages to your server over HTTPS.",
        "What leaves your phone." to "Your messages and files go to YOUR server only. Your server then talks to the models you set up " +
            "there. Nothing goes to the maker of A0 Pocket. There is no telemetry.",
        "What you need." to "An Agent Zero server that this phone can reach by an https:// address.",
    )

    val AGREEMENT = listOf(
        "Privacy" to listOf(
            "1. A0 Pocket has no account, no telemetry and no analytics. The maker of A0 Pocket receives nothing from this app.",
            "2. Your chats, keys and settings stay on this phone, or go only to the server or the model provider that you chose. " +
                "In A0 Lite, the agent can also send data to a website, for example to search the web or read a page. " +
                "Your phone's speech service can write out a voice note; on some phones it sends the sound to its maker. " +
                "Their own terms and privacy rules apply to what they receive.",
            "3. Keys and sign-ins are kept in this phone's secure store. \"Disconnect\", \"Remove key\" and \"Sign out\" delete them.",
        ),
        "No warranty and no liability" to listOf(
            "4. A0 Pocket is free, open-source software. It is provided \"as is\", with no warranty of any kind.",
            "5. An AI agent can be wrong. It can run commands that change or delete data. You decide which commands run, and you " +
                "are responsible for what you let it do.",
            "6. You are responsible for the cost at your model provider, for your plan's usage limits, and for keeping to that " +
                "provider's terms.",
            "7. As far as the law allows, the maker and the contributors of A0 Pocket are not liable for any loss, damage or cost " +
                "from the use of this app.",
        ),
        "Your choice" to listOf("8. If you do not agree, do not use the app. You can read this text again in Settings, About."),
    )
    const val STORED = "The app stores the version number of this text and the date of your \"I agree\". If the text changes, the app asks again."

    const val UNRESTRICTED = "In this mode the agent runs every command without asking. A wrong command can change or delete your " +
        "data. Use it only for a task you trust."
}

/** Screen 1: the two ways to use A0 Pocket. A phone that cannot run A0 Lite says why (O6). */
@Composable
fun ChooseScreen(onLite: () -> Unit, onServer: () -> Unit) = Page("A0 Pocket") {
    val no64 = PythonRuntime.unavailableReason()
    Choice(FirstStartText.LITE, no64 ?: FirstStartText.LITE_LINE, onLite.takeIf { no64 == null })
    Choice(FirstStartText.SERVER, FirstStartText.SERVER_LINE, onServer)
    Line(FirstStartText.BOTH)
}

/** Screen 2a or 2b: what the chosen path is, before the agreement. */
@Composable
fun PathScreen(lite: Boolean, onNext: () -> Unit) = Page(if (lite) FirstStartText.LITE else FirstStartText.SERVER) {
    (if (lite) FirstStartText.ABOUT_LITE else FirstStartText.ABOUT_SERVER).forEach { (head, body) -> Paragraph(head, body) }
    PocketButton("Next", onNext, Modifier.fillMaxWidth())
}

/** Screen 3: the agreement, the same on both paths. No "I agree", no next page. */
@Composable
fun AgreementScreen(onAgree: () -> Unit, onNotNow: () -> Unit) = Page("Before you start") {
    FirstStartText.AGREEMENT.forEach { (head, items) ->
        Text(head, style = MaterialTheme.typography.titleMedium, color = LocalPocket.current.text)
        items.forEach { Line(it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PocketButton("I agree", onAgree, Modifier.weight(1f))
        PocketButton("Not now", onNotNow, Modifier.weight(1f), quiet = true)
    }
    Text(FirstStartText.STORED, style = MaterialTheme.typography.labelMedium, color = LocalPocket.current.textSecondary)
}

@Composable
private fun Page(title: String, content: @Composable () -> Unit) = PocketTheme {
    Column(
        Modifier.fillMaxSize().background(LocalPocket.current.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = PocketSize.gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(PocketSize.gap),
    ) {
        LargeTitle(title)
        content()
    }
}

/** The whole card is the button; a path this phone cannot run is not clickable. */
@Composable
private fun Choice(title: String, line: String, onClick: (() -> Unit)?) =
    PocketCard(Modifier.fillMaxWidth().clip(RoundedCornerShape(PocketSize.card))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = LocalPocket.current.text)
        Text(line, style = MaterialTheme.typography.bodyMedium, color = LocalPocket.current.textSecondary)
    }

@Composable
private fun Paragraph(head: String, body: String) = Column {
    Text(head, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = LocalPocket.current.text)
    Line(body)
}

@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPocket.current.textSecondary)
