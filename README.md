# Forge AI

Open-source native Android **AI Assistant & Autonomous Agent** built with Kotlin, Jetpack Compose, and **Kado Managed Free**.

## Features
- **Obsidian Liquid Glass UI:** Open-canvas AI typography, composer capability menu, floating pill composer, and cardless settings.
- **Kado inference:** OAuth PKCE, SSE streaming, and tool calling for bounded general-purpose tasks.
- **Autonomous Skills:** Built-in & custom specialist skills (`Deep Web Researcher`, `UI/UX Taste Critic`, `Superpowers Planner`, `Concise Mode`, `Humanizer Editor`, `SEO & Content Auditor`, `Expert Council`) that the Agent can load autonomously via `use_skill` or that users can toggle in the Skills screen.
- **On-Device Tools:** `web_search`, `fetch_url`, `workspace_file_*`, `manage_tasks`, `run_utility`, and `use_skill`.
- **Security:** API keys encrypted with Android Keystore (`AES/GCM/NoPadding`).

## Kado configuration
Open Accounts → Kado → Connect Kado. The Kado client uses the documented Chat Completions API and displays the returned model ID.

Agent Mode supports bounded general tasks with existing tool approvals. Autonomous software development and Forge Dev Team execution are unavailable under Kado Managed Free. Team history and rollback remain available.

See [Kado OAuth PKCE](https://kado.so/docs/authentication/oauth-pkce) and [usage limits](https://kado.so/docs/usage-tiers).

## Supabase cloud account

Sign in or create a Forge Cloud account on the first screen. For email verification or password recovery, open the link on the Android device that requested it. Forge AI stores the Supabase session and PKCE verifier using a dedicated Android Keystore key. The existing Kado connection has its own credentials.

In the [Supabase redirect settings](https://supabase.com/dashboard/project/lxshjrjetrietruutpam/auth/url-configuration), allow both exact email redirect URLs.

- `com.forge.ai.supabase://auth/verify`
- `com.forge.ai.supabase://auth/recover`

Keep Email and Confirm email enabled. In the Confirm signup and Reset password templates, use the Supabase-generated verification link (`{{ .ConfirmationURL }}`) so Supabase can exchange the email link for a PKCE authorization code and deliver it to the app. Supabase’s default mailer is limited to authorized project team addresses and two messages per hour. Check the project’s existing [SMTP setup](https://supabase.com/docs/guides/auth/auth-smtp) before expecting email delivery to other addresses.

On each device, including after reinstall, sign in to the same account and enable **Accounts → Cloud Sync → Automatic sync**. Profile names sync separately when signed in. The app restores cloud history for that account and queues eligible new chat text, theme and Cortex preferences for upload. Existing device chats stay private. Attachments, tool logs, system messages and Cortex experiences stay on the device. Restore and upload for saved memories require the separate **Sync memory** opt-in. Deleting a chat or memory from this device hides its local copy. Its cloud copy stays available on other devices.

The app checks the Supabase access token with Forge Cloud before opening the main screen. A device that has already passed this check can open local data for up to seven days after the last successful check if Forge Cloud is temporarily unavailable. Cloud sync resumes after verification succeeds. The Accounts sheet shows the current connection and sync state. Forge Cloud and Kado restore credentials independently. Assistant is the default for a new chat. Choose Agent Mode in the composer’s capabilities menu.

### Cloud verification

The Android app uses the Supabase publishable key and the signed-in user's token. Keep privileged keys out of the APK. The existing Worker at `https://forge-ai-api.forgeai08.workers.dev` handles `GET /health` and authenticated `GET /api/me`. Supabase PostgREST enforces access to cloud data directly. Check that RLS allows each user to select, insert and update only their own rows, including ownership of a message’s parent chat.

For an end-to-end check, use two installations and a test account. Enable automatic sync, create a new chat and change the display name and theme. Confirm the other installation restores them. Make a change offline, reconnect and check the second device receives it once. Check that a private memory stays local, then opt in on both devices and verify a newly saved test memory restores. Sign out and confirm a different account cannot see the first account’s cloud data. Keep the original installation intact until the restore is confirmed.

## Build
```bash
gradle testDebugUnitTest assembleDebug --no-daemon
```

## License
MIT License — see [LICENSE](LICENSE).
