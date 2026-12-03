# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **"Forget this server" must clear the stored key.** Stage 11's Forget clears `PocketServer.url` and
  `.key`, which today live only in memory. Pairing (A3, Stage 12) adds the Keystore store. Bar: after a
  Forget, a cold start finds no address and no key, proven by a unit test that goes red when the clear
  is removed.
- **"Forget this server" wraps to two lines at font scale 1.3** on the Settings screen (seen on the
  emulator, Stage 11). It is readable and it works. Bar: the button text fits one line at font scale
  1.3, or the two buttons stack.
- **Three comments still name the removed A0PocketService.** `chat/ChatRepository.kt:51`,
  `service/NotificationHelper.kt:14` and `ui/main/MainScaffold.kt:98` describe a service that left at
  Stage 7 (the fourth left with `NotificationsRepository.kt` at Stage 11). Bar: no comment in `app/src`
  names a class that no longer exists, checked when the old chat and notification code is removed.
- **The chat screens are not yet seen on a phone.** They need a paired server, so their phone check
  (both modes, font scale 1.3, 200 messages, a queued and a steered message) runs once against a
  throwaway Agent Zero at Stage 12b, with the other server checks. Bar: that run's screenshots and
  its crash log (0 lines) in the build record.

- **The string mirror is out of date.** `docs/internal/TEMPLATES.md` mirrors `strings.xml`, but its
  setup rows still say the old welcome text ("over your tailnet"). The app reads only `strings.xml`,
  so users do not see it. Bar: every row in the mirror equals its string in `strings.xml`, checked when
  the pairing screen's strings change.
- **The app has no About screen yet.** The welcome text says the app is unofficial, but the credit to
  Agent Zero (MIT) and the third-party licence list are not in the app. Bar: an About screen that names
  A0 Pocket as an unofficial client for Agent Zero, credits its MIT licence, and lists the libraries
  with their licences.
