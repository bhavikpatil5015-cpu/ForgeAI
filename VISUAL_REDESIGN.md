# Forge presentation redesign

The Compose presentation now uses theme-aware Material 3 tokens, persistent System / Obsidian / Light appearance, a unified chat composer with model selection and agent controls, aligned navigation items, a searchable model sheet, and settings category navigation. Runtime diagnostics and all FCC action callbacks remain on Models & Runtime. Existing provider and skill administration remains available from the corresponding categories.

Terminal, team and workspace use the shared ForgePageHeader. Terminal displays actual readiness/execution state and keeps command input inside IME insets. Workspace uses compact file/task rows. Team preserves execution traces, approvals, resume and rollback actions.

## Visual verification still required

No emulator or Compose preview renderer was available in this environment. No before/after screenshots were generated. On-device checks remain required for:

- Both themes, including Markdown/code contrast and all dialogs/sheets.
- Small phones, landscape and split-screen.
- Keyboard opening/closing in chat, terminal, team and workspace.
- Large system font scales and accessibility traversal.
- Drawer and composer animation smoothness.
- Streaming output, long tool traces, long model names and large attachments.

Build and regression-test results are reported in the task response. Automated unit tests cannot validate pixel layout, keyboard overlap or animation smoothness.
