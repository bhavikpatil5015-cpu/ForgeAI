# Forge AI Phase 2.4.2

## UI changes

- Applied the requested charcoal palette and refined light surfaces. Added circular header controls and a translucent header over the scrolling chat.
- Sized the drawer to 82% of available width, grouped Team, Workspace and profile shortcuts, replaced filter chips with a dropdown and moved search, overflow and settings to the bottom.
- Centered the mode pill and separated the expanding text field from the action row. Added a capability popup for Cortex, Web, tools and available voice controls. Kado remains the sole provider.
- Anchored attachment selection to the plus button. Image selection excludes video. Thumbnails, available text excerpts and file references appear alongside removal controls.
- Added expandable citations, animated prompt and output expansion, reduced-motion voice feedback and a collapsing settings header. Retained progressive Markdown, the existing timeline, recorded statuses, copy controls, near-bottom following and recovery actions.

## Modified source files

Relative to app/src/main/java/com/forge/ai/

- ui/theme/Theme.kt
- ui/theme/Color.kt
- ui/components/ForgeControls.kt
- MainActivity.kt
- ui/components/AttachmentSheet.kt
- ui/screens/ChatScreen.kt
- ui/screens/SettingsScreen.kt
- ui/components/MessageBubble.kt
- ui/components/ForgePage.kt
- ui/components/ToolExecutionCard.kt
- ui/components/ForgeAnimations.kt

## Validation and limitations

Compilation and 12 focused JVM tests passed. One full run passed all 114 tests with no skips. Its advanced Cortex fixture recorded 110/110. The final debug build succeeded in 45 seconds.

APK at /data/user/0/ai.antigem/files/home/projects/ForgeAI/app/build/outputs/apk/debug/app-debug.apk

Physical device, TalkBack, keyboard, picker, voice, animation performance and live-service checks are NOT TESTED. File previews use available attachment data. Imported binary files can appear as references. Tool output remains subject to existing limits and redaction. No backend, provider, execution or Cortex logic changes.

## Final micro UI/UX polish

- Added a shared rounded, translucent floating menu surface and applied it to model, capability, mode, conversation, history, attachment, user-message and team-history menus. Menus use native outside-tap dismissal and retain their existing actions.
- Refined the Kado panel spacing, provider state, selection mark and truncation. Removed duplicated provider labeling from response metadata. The app currently exposes only Kado and no model catalog, provider usage progress or reset data; the UI therefore does not invent model counts, extra models, quotas or timers.
- Tightened chat and settings header control sizing, code-card border weight, tool status treatment, and attachment option rows while preserving existing response rendering and execution events.

### Final validation

- Focused validation: `:app:compileDebugKotlin` and selected Phase24 UI/Kado unit tests passed.
- Full `:app:testDebugUnitTest` suite passed.
- `:app:assembleDebug` passed.
- Final debug APK: `/data/user/0/ai.antigem/files/home/projects/ForgeAI/app/build/outputs/apk/debug/app-debug.apk` (33 MB).

### Files refined in the final polish pass

- `app/src/main/java/com/forge/ai/ui/components/ForgeControls.kt`
- `app/src/main/java/com/forge/ai/ui/components/ForgePage.kt`
- `app/src/main/java/com/forge/ai/ui/components/MessageBubble.kt`
- `app/src/main/java/com/forge/ai/ui/components/AttachmentSheet.kt`
- `app/src/main/java/com/forge/ai/ui/screens/ChatScreen.kt`
- `app/src/main/java/com/forge/ai/ui/screens/ForgeTeamScreen.kt`
