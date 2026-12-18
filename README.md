# Forge AI

Open-source native Android **AI Assistant & Autonomous Agent** built with Kotlin, Jetpack Compose, and **NVIDIA NIM**.

## Features
- **Obsidian Liquid Glass UI:** Open-canvas AI typography, frosted capsule mode switcher, floating pill composer, and cardless settings.
- **NVIDIA NIM Provider:** Live `/v1/models` discovery, SSE streaming (`Assistant` mode), and parallel multi-step tool calling (`Agent` mode) with exponential backoff retry.
- **Autonomous Skills:** Built-in & custom specialist skills (`Deep Web Researcher`, `UI/UX Taste Critic`, `Superpowers Planner`, `Concise Mode`, `Humanizer Editor`, `SEO & Content Auditor`, `Expert Council`) that the Agent can load autonomously via `use_skill` or that users can toggle in the Skills screen.
- **On-Device Tools:** `web_search`, `fetch_url`, `workspace_file_*`, `manage_tasks`, `run_utility`, and `use_skill`.
- **Security:** API keys encrypted with Android Keystore (`AES/GCM/NoPadding`).

## Build
```bash
gradle testDebugUnitTest assembleDebug --no-daemon
```

## License
MIT License — see [LICENSE](LICENSE).
