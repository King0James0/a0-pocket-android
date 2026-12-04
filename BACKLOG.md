# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **The chat screens have no "What is new" bell.** Tasks, Terminal and Settings show it in their top bars;
  the chat screen, the New chat screen and the Chats list do not (seen on the emulator, Stage 12b). A chat's
  reply rows are the rows a user most likely wants from there. Bar: those three screens show the same bell,
  and the walk opens the list from a chat.
- **Agent Zero's markdown shows as raw text in the chat bubbles.** Its greeting shows `**Hello!**` with the
  stars (seen on the emulator, Stage 12b), because `MessageBubble` draws the text as plain `Text`
  (`ui/chats/Bubbles.kt`) and the app has no markdown renderer. Bar: a reply with bold, italics, a list,
  inline code, a code block and a link shows each one formatted and with no markup characters, checked by a
  JVM test of the text conversion and once on the emulator; the copy button still copies the reply's own text.
- **"Forget this server" wraps to two lines at font scale 1.3** on the Settings screen (seen on the
  emulator, Stage 11). It is readable and it works. Bar: the button text fits one line at font scale
  1.3, or the two buttons stack.
- **One comment still names the removed A0PocketService.** `service/NotificationHelper.kt:14`
  describes a service that left at Stage 7 (the other three left with their code at Stages 11 and 12).
  Bar: no comment in `app/src` names a class that no longer exists, checked when the old notification
  code is removed.

