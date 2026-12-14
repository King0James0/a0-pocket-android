# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **The terminal cannot select or copy text, and it is a plain text view, not a real terminal.** James,
  2026-12-13: in the terminal he cannot highlight and copy any text; he wants a better, richer terminal.
  Cause, found in the code (2026-12-13): `ConnectedView` (`ui/terminal/TerminalScreen.kt`) shows the
  scrollback in one plain `Text` with no `SelectionContainer`, so a long press does nothing. The
  scrollback is a string: `TerminalViewModel.stripAnsi` removes every escape sequence, so there are no
  colors and no cursor control, and full-screen programs (vim, nano, htop, tmux, less) look garbled, as
  its own comment says. Input goes through a separate one-line command box, so Tab, Ctrl-C, Esc and the
  arrow keys cannot be sent. Bar: (1) Select and copy: a long press selects text in the terminal, with
  drag handles and Copy, and a "Copy all" action copies the visible scrollback; Paste puts the clipboard
  into the shell. (2) A real terminal emulator: colors, bold and underline show; cursor control and the
  alternate screen work, so vim, nano, htop, tmux and less draw correctly; the pty size follows the
  screen size and changes on rotation and when the keyboard opens. Use a proven, maintained terminal
  emulator library over a hand-rolled one (licence checked before it is added, and its checksum entered
  in `gradle/verification-metadata.xml`). (3) Keys: the user types into the terminal itself, and a row of
  extra keys gives Esc, Tab, Ctrl, Alt, the four arrows and `| ~ / -`. (4) Pinch changes the font size,
  and the size is kept. (5) A web link in the output opens in the browser on a tap. Checked once on the
  emulator against a throwaway SSH host: select and copy a line, paste it back, `ls --color` shows
  colors, vim opens and quits with Esc `:q`, htop draws and resizes on rotation, Ctrl-C stops `sleep 100`.
- **Files that Agent Zero sends do not show, and its file links do nothing.** James, 2026-12-10, on the
  phone: he cannot see the attachments, and a tap on a link in a reply does not show what it points to.
  Agent Zero sends a file to the user as a link in the reply text, not as an attachment: `file://<path>`,
  `img://<path>`, or a bare path such as `/a0/usr/workdir/report.pdf`. Its web UI turns these into a
  download, a picture, or the file browser (`webui/js/messages.js`: `convertFilePaths`,
  `convertImgFilePaths`, `convertPathsToLinks`; `openFileLink` in `file-browser-store.js`). A0 Pocket does
  not: `ReplyText` (`ui/chats/ReplyText.kt`) opens only `http://` and `https://` links, by design, so a
  `file://` link does nothing; an `img://` picture does not load; a bare path is not a link. Also, the
  plugin's `resolve_attachment` (`helpers/chats.py`) serves only files in the chat's own attachment
  folder, so the app has no way to get a file from Agent Zero's work folder. (Found in the code, 2026-12-10;
  not yet checked on a phone with a known reply.) Bar: (1) a new keyed plugin route serves one file by its
  Agent Zero path, with the same limits as the web UI's own download (no path outside what the web UI
  allows), and a door test refuses `..` and a path outside those limits. (2) In a reply, a `file://` link
  and a bare file path show as a file row (name, size); a tap downloads it with progress and opens it with
  the phone's own app for that file type, as `FileChip` does. (3) An `img://` picture shows in the bubble
  and opens full screen, as `Picture` does. (4) A web link still opens in the browser; any other link
  shows its target in a short message, so a tap never does nothing. Checked once on the emulator with one
  reply that holds a PDF as `file://`, a picture as `img://`, a bare path and a web link.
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

