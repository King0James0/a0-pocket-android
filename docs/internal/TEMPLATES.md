# TEMPLATES

Mirror of `app/src/main/res/values/strings.xml`. Update this markdown first, then sync to XML. The app reads only from `strings.xml`.
Most screen text is not a string resource: it lives in the Kotlin text objects next to each screen (for example `ui/settings/SettingsText.kt`), and those are not mirrored here.

## App

| Resource ID | User-facing string |
|---|---|
| `app_name` | A0 Pocket |

## Main scaffold tab labels

| Resource ID | User-facing string |
|---|---|
| `tab_tasks` | Tasks |
| `tab_terminal` | Terminal |

## Terminal — SSH setup

| Resource ID | User-facing string |
|---|---|
| `terminal_setup_header` | SSH key setup |
| `terminal_setup_body` | Install this device's public key on your SSH host to enable the shell. Two ways: copy the key itself and append it manually, or copy the one-shot install command below and paste it into an SSH session on that host. |
| `terminal_setup_generating` | Generating keypair in Keystore… |
| `terminal_setup_copy_key` | Copy public key |
| `terminal_setup_copy_command` | Copy install command |
| `terminal_setup_command_header` | One-shot install command |
