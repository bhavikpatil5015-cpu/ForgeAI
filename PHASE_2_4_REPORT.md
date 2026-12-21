# Forge AI Phase 2.4

The written UI specification guided the redesign. The initial redesign used the written specification. The response rendering update used the two supplied screenshots. The app continues to use its existing Compose navigation host, settings store, Kado provider and Phase 2.3 Cortex implementation.

## Modified files

Paths below are relative to `app/src/main/java/com/forge/ai/`.

| File | Changes |
|---|---|
| MainActivity.kt | Drawer actions, date-grouped conversation filters, profile, workspace and settings navigation |
| ui/theme/Color.kt | Forge orange #F97316 |
| ui/theme/Theme.kt | OLED and light surfaces, animated theme changes, system bar contrast and persisted display preferences |
| ui/theme/Type.kt | Reading size |
| ui/components/ForgeControls.kt | Press feedback and haptics |
| ui/screens/ChatScreen.kt | Centered header, conversation menu, minimal welcome, mode selection, composer and Kado, Cortex and Web controls |
| ui/screens/SettingsScreen.kt | Grouped search, theme previews, profile, chat, languages, home, notifications, providers, Cortex diagnostics, agent controls, Dev Team and connection links, Web, skills, shared file search and preview, history, privacy, recovery and help |
| ui/screens/AdvancedSettingsScreen.kt | Global context and skill descriptions |
| ui/state/ForgeViewModel.kt | Explicit mode selection using existing Cortex preferences |
| ui/components/AttachmentSheet.kt | Outlined media and document actions |
| ui/components/ForgeMarkdownRenderer.kt | Heading, paragraph, table, link and error styling |
| ui/components/CodeBlockCard.kt | Scrollable controls and monospace sizing |
| ui/components/MessageBubble.kt | Compact status, expandable activity, numbered citations, sign-in recovery and hidden reasoning |
| ui/components/TaskControls.kt | File operation result and error styling |

Added `app/src/test/java/com/forge/ai/Phase24UiTest.kt`. This report is `PHASE_2_4_REPORT.md`.

## Initial redesign validation

- Kotlin compilation succeeded. Three focused JVM checks passed for search, Markdown segmentation and reasoning visibility.
- One full debug unit suite passed 112 tests with zero skipped, failed or errored. Its existing advanced Cortex fixture column passed 110 of 110 cases.
- One debug build succeeded in 41 seconds. APK at `/data/user/0/ai.antigem/files/home/projects/ForgeAI/app/build/outputs/apk/debug/app-debug.apk`.

## Limits

Device and screenshot comparisons, touch targets, keyboard behavior, TalkBack, rotation, animation smoothness and live services are NOT TESTED. The workspace view searches and previews existing shared files. Changes still go through the authorized Agent workflow. Kado is the only model service shown. No quota estimates or additional providers were added.

## Advanced response rendering — final Phase 2.4 APK

- MessageBubble.kt and ToolExecutionCard.kt now display individual events in recorded order with icons, status, elapsed time when recorded, expandable arguments, horizontally scrollable output and copy. Long prompts collapse after seven displayed lines. The timeline precedes the final answer because the existing Agent loop supplies operations followed by final content.
- ForgeControls.kt, CodeBlockCard.kt and TaskControls.kt share a twelve-line preview and remaining line count. The task view keeps artifact saving. ForgeMarkdownRenderer.kt keeps incremental Markdown and avoids redundant reasoning parsing for plain responses.
- ForgeAnimations.kt uses an orange spark with reduced-motion support. ChatScreen.kt tracks distance from the bottom, offers a centered jump button and strips unfinished reasoning from speech. ForgeViewModel.kt reconciles existing event IDs and tracks concurrent tool progress.
- Phase24UiTest.kt adds presentation checks for statuses, tool labels, line counts, follow distance and speech. All 35 selected tests passed. Two icon variants and formatter reuse were subsequently compiled in the final successful debug build. The full benchmark was not repeated.
- Cards show only recorded data. Existing upstream redaction and output length caps still apply. No terminal events, speculative verification steps or synthetic exit codes are added. On-device visual and gesture checks remain NOT TESTED.

Final APK at `/data/user/0/ai.antigem/files/home/projects/ForgeAI/app/build/outputs/apk/debug/app-debug.apk`.
