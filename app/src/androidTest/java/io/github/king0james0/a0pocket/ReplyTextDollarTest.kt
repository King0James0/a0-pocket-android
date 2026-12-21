package io.github.king0james0.a0pocket

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.king0james0.a0pocket.ui.chats.ReplyText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R7: a reply with prices in dollars is drawn as written. On James's phone "BTC: $45,098 / ETH: $1,477.24 /
 * SOL: $57.55" showed as "BTC: 1,477.24" and "SOL: 57.55": the parser read the text between two `$` as a formula,
 * and the renderer drew no formula and no `$`. CONTROL: markdown still applies (no asterisks around bold).
 */
@RunWith(AndroidJUnit4::class)
class ReplyTextDollarTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun dollarPricesAreDrawnAsWritten() {
        ui.setContent { ReplyText("BTC: \$45,098\nETH: \$1,477.24\nSOL: \$57.55\n\nThat is **all**.") }
        ui.onNodeWithText("BTC: \$45,098", substring = true).assertExists()
        ui.onNodeWithText("ETH: \$1,477.24", substring = true).assertExists()
        ui.onNodeWithText("SOL: \$57.55", substring = true).assertExists()
        ui.onNodeWithText("That is all.").assertExists()
        ui.onAllNodesWithText("**", substring = true).assertCountEquals(0)
    }
}
