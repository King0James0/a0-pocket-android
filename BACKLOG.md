# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **The string mirror is out of date.** `docs/internal/TEMPLATES.md` mirrors `strings.xml`, but its
  setup rows still say the old welcome text ("over your tailnet"). The app reads only `strings.xml`,
  so users do not see it. Bar: every row in the mirror equals its string in `strings.xml`, checked when
  the pairing screen's strings change.
- **The app has no About screen yet.** The welcome text says the app is unofficial, but the credit to
  Agent Zero (MIT) and the third-party licence list are not in the app. Bar: an About screen that names
  A0 Pocket as an unofficial client for Agent Zero, credits its MIT licence, and lists the libraries
  with their licences.
