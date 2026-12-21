package io.github.king0james0.a0pocket.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import io.github.king0james0.a0pocket.BuildConfig
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.ui.setup.FirstStartText
import io.github.king0james0.a0pocket.ui.components.A0PocketScaffold
import io.github.king0james0.a0pocket.ui.theme.A0PocketColors

/**
 * About: the app is an unofficial client, the credit to Agent Zero's MIT licence, and the
 * libraries in the app with their licences. AboutLibraries' Gradle plugin writes that list at build time.
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    A0PocketScaffold(title = "About", onBack = onBack) { pad ->
        LibrariesContainer(
            modifier = Modifier.fillMaxSize().padding(pad),
            header = {
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(AboutText.version(BuildConfig.VERSION_NAME), color = A0PocketColors.TextPrimary,
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(AboutText.UNOFFICIAL, color = A0PocketColors.TextPrimary, fontSize = 13.sp)
                        Text(AboutText.AGENT_ZERO_LICENCE, color = A0PocketColors.TextPrimary, fontSize = 13.sp)
                        Text(AboutText.AGENT_ZERO_SOURCE, color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                        FirstStartText.AGREEMENT.forEach { (head, items) ->                     // L4: the agreement, again
                            Text(head, color = A0PocketColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 8.dp))
                            items.forEach { Text(it, color = A0PocketColors.TextPrimary, fontSize = 13.sp) }
                        }
                        ConfigManager.agreedAt?.let {
                            Text("You agreed to version ${ConfigManager.agreedVersion} of this text on ${it.take(10)}.",
                                color = A0PocketColors.TextSecondary, fontSize = 12.sp)
                        }
                        Text(AboutText.LIBRARIES, color = A0PocketColors.TextSecondary, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
        )
    }
}
