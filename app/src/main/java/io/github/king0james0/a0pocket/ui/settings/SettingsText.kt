package io.github.king0james0.a0pocket.ui.settings

import io.github.king0james0.a0pocket.config.ConfigManager.ThemeMode
import io.github.king0james0.a0pocket.live.LineState

/** The settings screen's words (A9), kept apart from Compose for the unit tests. */
object SettingsText {
    fun line(state: LineState): String = when (state) {
        LineState.Live -> "Connected"
        LineState.Connecting -> "Connecting…"
        LineState.NotPaired -> "Not paired"
        LineState.Off -> "Not connected (the app connects while it is on screen)"
        is LineState.Waiting -> "Cannot reach the server. Next try in ${(state.retryInMs + 999) / 1000} s."
    }

    fun mode(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> "As the phone"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }

    /** After "Disconnect": the phone always forgets the server; [serverAgreed] says if the server did too. */
    fun forgotten(serverAgreed: Boolean): String? = if (serverAgreed) null else
        "The phone is disconnected, but the server did not answer. It still lists this phone: remove it in " +
            "Agent Zero, in the a0 pocket plugin's settings."
}
