# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **The app has no projects.** Agent Zero (build of 2026-11-17) ships a built-in plugin, Sidebar Folders
  (`plugins/_sidebar_folders`, "Organize chats and tasks by project"). Its sidebar shows each project as a
  folder with the project title, and the project's chats nest under it. A0 Pocket shows a project's chats
  as plain chats in one flat list (seen on a real phone, 2026-12-08). The app also cannot make a
  project or start a chat in one. The cause: the plugin's `chats.summary` (`helpers/chats.py`) sends no
  project field, and the app has no project screen or code. Agent Zero has the data: `api/projects.py`
  (`list`, `create`, `activate`) and the chat's project metadata. Bar: (1) `chats_list` sends each chat's
  project (name, title, color), and a new keyed route lists the projects. (2) The Chats list shows each
  project as a titled folder row in the project's color, with its chats nested under it; a tap folds
  and unfolds it; chats with no project stay in the plain list. (3) A "New project" action makes a project
  (title, description, color) through Agent Zero's own project code. (4) "New chat" from a folder starts
  the chat in that project. Checked by a door test of the routes, and once on the emulator against a
  server with one project and two of its chats: the folder shows its title, both chats nest under it,
  and a new project and a chat made in it from the phone show the same way in the Agent Zero web UI.
- **A chat has no "go to the bottom" button.** In a long chat, the user scrolls up to read, and then must
  swipe many times to get back to the newest message. `ChatThreadScreen` (`ui/chats/ChatThreadScreen.kt`)
  scrolls to the end only when a new row comes in. Bar: when the list is not at its last row, a round
  down-arrow button shows above the composer, at the center. One press scrolls to the last row, and the
  button then hides. At the last row the button does not show. It has a content description for
  TalkBack. This is checked once on the emulator with a chat longer than two screens.
- **A voice recording records silence when the app is minimized or the screen locks.** Tests on a real
  phone, 2026-12-07: the file keeps growing, but after the minimize the sound drops to about -87 dB
  (the room is about -55 dB), or to pure silence. The cause: `VoiceRecorder` (`chat/VoiceRecorder.kt`)
  runs `MediaRecorder` from the screen only. The app has no foreground service and no
  `FOREGROUND_SERVICE_MICROPHONE` permission. Android sends silent audio to an app in the background
  that has no microphone foreground service. Use cases: the user has to switch apps while recording, or a
  long voice note runs until the phone locks. Bar: recording runs in a foreground service of type
  `microphone` with an ongoing notification (time recorded, a Stop button). A recording has no time
  limit of its own: minimized or locked, it keeps real sound until the user presses Stop (in the app or
  in the notification) or the file reaches `MAX_BYTES` (about 3.6 hours). Checked once on a real phone
  with one recording: 5 minutes minimized, then 10 minutes with the screen locked, then Stop from the
  notification (measured: the sound level in every minute stays near the room level, not -87 dB or
  silence, and the file length matches the time recorded).
- **The chat screens have no "What is new" bell.** Tasks, Terminal and Settings show it in their top bars;
  the chat screen, the New chat screen and the Chats list do not (seen on the emulator). A chat's
  reply rows are the rows a user most likely wants from there. Bar: those three screens show the same bell,
  and the walk opens the list from a chat.
- **Agent Zero's markdown shows as raw text in the chat bubbles.** Its greeting shows `**Hello!**` with the
  stars (seen on the emulator), because `MessageBubble` draws the text as plain `Text`
  (`ui/chats/Bubbles.kt`) and the app has no markdown renderer. Bar: a reply with bold, italics, a list,
  inline code, a code block and a link shows each one formatted and with no markup characters, checked by a
  JVM test of the text conversion and once on the emulator; the copy button still copies the reply's own text.
- **"Forget this server" wraps to two lines at font scale 1.3** on the Settings screen (seen on the
  emulator). It is readable and it works. Bar: the button text fits one line at font scale
  1.3, or the two buttons stack.

