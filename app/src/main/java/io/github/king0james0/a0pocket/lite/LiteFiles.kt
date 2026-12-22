package io.github.king0james0.a0pocket.lite

import android.content.Context
import io.github.king0james0.a0pocket.api.PocketApiException
import java.io.File

/** The files of A0 Lite's chats: what the agent makes and what the user gives it, both on this phone. */
object LiteFiles {
    /**
     * The file behind a [path] that a chat names. Only A0 Lite's work folder and the open [chat]'s own folder are
     * open: a path that ends anywhere else, also through `..` or a symbolic link, is refused with a sentence.
     */
    fun find(context: Context, chat: String?, path: String): File =
        find(context.dataDir, A0Lite.work(context), chat?.let { File(A0Lite.chats(context), it) }, path)

    internal fun find(data: File, work: File, chat: File?, path: String): File {
        // Android has two names for an app's own folder: /data/data/<app> and /data/user/<n>/<app>
        val own = Regex("^/data/(?:data|user/\\d+)/${Regex.escape(data.name)}(?=/)").find(path)
            ?.let { data.path + path.substring(it.range.last + 1) } ?: path
        val named = if (own.startsWith("/") || File(own).isAbsolute) File(own) else File(work, own)
        val real = runCatching { named.canonicalFile }.getOrNull()
        if (real == null || listOfNotNull(work, chat).none { real.toPath().startsWith(it.canonicalFile.toPath()) })
            throw PocketApiException(0, "path_forbidden", "This file is outside A0 Lite's work folder.")
        if (!real.isFile) throw PocketApiException(0, "not_found", "This file is no longer on the phone.")
        return real
    }
}
