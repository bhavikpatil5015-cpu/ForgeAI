# Forge Cortex 2.2 validation

The Android debug build passed signature verification. Its SHA-256 is `e737c4ae4f23886815cb5edd3f8ec90750e492018ba24f865a516e96082102b8`.

## Scope

The Assistant uses CortexEngine.advanced with the existing router, tool selector, streaming client and MCP loop. Supported local calculations and clock queries bypass inference. The expression parser uses a closed grammar with depth, size and precision limits. Decimal arithmetic is cross-checked using floating-point evaluation or accounting identities, depending on the operation. The markup regression returned ₹62.40 profit at 2.6% and the follow-up returned ₹91.50 loss at 3.8125%.

EvidenceVerifier and TemporalIntelligence check retrieved passages, topic terms, labeled dates and citation IDs. ResponseValidator and CorrectionEngine gate selected drafts and can restore a missing citation for a unique exact match. No additional model correction loop was enabled. General answers remain unverified. The checks cannot guarantee truth or detect all indirect instructions. Ordinary streaming can precede the final validation decision.

FailureRecovery limits retries to safe cases. The existing Kado authentication and quota logic remains in use. Agent tool starts wait for a durable chat checkpoint. Resume after tool activity reports progress and requires review. Dev Team retains its existing executor restriction, separate workflow, completed-role context and replay checks. ExperienceStore, ExperienceRetriever and CortexEvaluator use bounded structured metadata inside chat history. Retrieval is limited to verified successes from this chat, with personal memory enabled. The cap is 32 records per chat, filtered to 30 days on load, append and retrieval. There is no background purge. Clear controls appear in Agent Configuration when idle with saved experiences.

## Results

25 focused tests passed, included in 80 passing JVM tests, zero skipped. The benchmark test checks fixture coverage and records per-case outcomes separately. A passing benchmark harness does not imply all cases matched.

| Mode | Expected outcome | Completed | Verified | Withheld | Median local time |
|---|---:|---:|---:|---:|---:|
| Baseline | 59/110 | 100/110 | 0 | 0 | 0.055 ms |
| 2.1 | 59/110 | 100/110 | 0 | 0 | 0.782 ms |
| 2.2 | 109/110 | 65/110 | 27 | 35 | 1.692 ms |

CortexBenchmarkTest replays 110 synthetic cases per mode at the event boundary. It uses a fixed clock in Asia/Kolkata and identical input fixtures. Baseline uses the memory formatter and passes events through. 2.1 uses prepare and passes events through. 2.2 uses advanced, local answers or guard. These are policy comparisons, not separate installed binaries or measurements of model intelligence. No inference calls or billed tokens were used by this benchmark. Live token counts, provider latency and live answer quality are NOT TESTED.

Accuracy means matching the fixture oracle, including correctly withholding bad answers or propagating errors. Completion counts nonempty answers even when wrong and includes 11 context checks. Each mode received 10 injected errors. Of 35 withheld answers, 34 were expected. Case 95 rejected a valid paraphrase. PHASE_2_2_RESULTS.csv lists all failures by zero-based fixture ID. The latency is one local sample per fixture including preparation and event processing, without external IO. Related variants and deliberately flawed drafts limit generalization.

## Reproduction

Run from ForgeAI with the configured Android SDK and Gradle.

```sh
gradle --offline :app:testDebugUnitTest --tests '*Cortex*' --tests '*KadoIntegrationTest'
gradle --offline :app:testDebugUnitTest
```

The CSV is generated in app/build/cortex-benchmark.csv when the benchmark executes. Use --rerun-tasks to bypass Gradle caching. Live Kado, remote MCP, real search, installed-device lifecycle and Dev Team provider execution are NOT TESTED. See PHASE_2_3_BACKLOG.md for pending validation and limitations.
