package io.github.king0james0.a0pocket.demo

/** The demo agent's answers: invented text only, no real name, host or address (A10, house rule 17). */
object DemoReplies {
    fun answer(prompt: String): String {
        val p = prompt.lowercase()
        return when {
            "weather" in p -> "This is demo mode, so there is no real forecast. On a paired server, Agent Zero can look it up for you."
            "task" in p || "schedule" in p -> "Open Tasks from the menu. In demo mode you can make, run, turn off and delete tasks; nothing reaches a server."
            "hello" in p || "hi" == p.trim() -> "Hello! This is a demo chat. Pair the app with your Agent Zero server to talk to your own agent."
            else -> "This is a demo answer. In a real chat, your Agent Zero server answers here, and the reply grows word by word, as this one did."
        }
    }
}
