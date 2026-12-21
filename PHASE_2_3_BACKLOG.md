# Forge Cortex follow-up backlog

Phase 2.3 implementation completed locally. See PHASE_2_3_REPORT.md for the change list and validation. The original findings below provide historical context.

## Remaining work after Phase 2.3

- P1 — Validate real Kado connection reuse, OAuth rotation, quotas, MCP expiry, browser interaction, task interruption and separate Dev Team execution. Live and installed-device checks are NOT TESTED.
- P1 — Verify recovery across process death during approval, disk failure and ambiguous commits. Keep manual review for unknown outcomes. Read caching and verified mutation reuse are turn-local. Multi-file operations and archive extraction are not transactional.
- P1 — Expand evidence coverage beyond conservative grammatical variants. Check conflicting numbers in free prose, source identity, event versus publication dates, regional formats and multi-clause statements. Verify dynamic product pages and redirects with live sources.
- P1 — Exercise permission revocation during in-flight network calls and server changes. Explicit MCP selection requires Web and Agent in chat. Verify large catalogs, ambiguous skill aliases, redirects and browser approval on device.
- P2 — Extend multilingual math beyond supported rates and discount follow-ups. Review ambiguous operand ordering, fee basis, compounding periods and complex multi-turn requests.
- P2 — Check actual battery use, first-token latency, UI states, rendering of long answers, context relevance, agent step limits and storage recovery on device.

## Original findings before implementation

| Priority | Finding | Acceptance test |
|---|---|---|
| P1 | Case 95 rejects a supported paraphrase because evidence matching requires exact sentences. | Accept faithful paraphrases without accepting reversed claims, changed numbers, wrong dates or different entities. |
| P1 | Current evidence checks use topic overlap, host suffixes, labeled ISO dates and limited conflict patterns. Freshness is frequently unknown. | Test primary sources, regional date formats, corrections, conflicting reports and reliable event metadata on a curated corpus. |
| P1 | Open-domain truth, implicit contradictions and action claims outside the supported patterns remain unverified. | Evaluate multi-claim answers, missing requirements, multilingual action statements and malicious external content. |
| P1 | Safe resume requires manual review after tool activity. Read caching is turn-local. | Exercise process death before and after approval, persistence failure, cancellation and ambiguous network commits. Verify no duplicate writes. |
| P1 | Live Kado, MCP servers, real browsing, physical device UI and deployed Dev Team execution are NOT TESTED. | Run consented, quota-bounded end-to-end trials when authorized sessions and supported capabilities are available. |
| P2 | Unsupported mathematical prose, precision extremes and ambiguous compounding schedules need clarification. | Extend independently checked grammars with a larger multilingual financial and unit corpus. |
| P2 | The offline fixture set contains related variants and injected errors. Local processing overhead is measurable. | Add blinded independent tasks, repeated warm trials and paired provider measurements of cost, quality and time to first token. |
| P2 | Experience retrieval is category-based. It only tunes a narrow set of budget and strategy choices. | Measure improvement against a no-history control while auditing deletion and isolation across devices and backups. |

## Advanced capability upgrade follow-up

These items extend the original backlog. Case 95 still rejects a faithful paraphrase. Claims on other lines can now survive a rejected claim.

| Priority | Current behavior or gap | Acceptance test |
|---|---|---|
| P1 | Browser tabs render isolated fetched documents. Network subresources, authenticated browsing, form submission, downloads and remote state changes are unavailable. Inline behavior depends on WebView support. | Exercise real Android pages, dynamic rendering, approved page changes and attempted private redirects. Require an enforceable network boundary before enabling networked page actions. |
| P1 | DOM inspection uses HTML and ARIA semantics. The preview and JPEG capture do not supply native accessibility nodes or screenshot reasoning to Kado. | Test TalkBack labels, stale nodes, nested frames, tab changes, renderer failure and rotation. Verify privacy before any image export. |
| P1 | MCP OAuth requires a registered public client and same-origin root issuer with S256 metadata. No dynamic registration, cross-origin issuers or legacy standalone SSE transport. Token exchange and rotation are NOT TESTED live. | Test on an authorized server, including rejected callbacks, grants, revoked refresh tokens, endpoint changes and discovery recovery. |
| P1 | The MCP catalog limits pages and HTTPS resource targets. The schema validator implements a subset of JSON Schema. Remote text and descriptions remain untrusted. | Add adversarial schemas, resource templates, additional transported content and server changes during approval. Verify fail-closed behavior. |
| P1 | Model-selected workspace mutations are sequential with individual approvals and revision checks on edits. A batch is not a transactional unit. Archive interruption can leave partial files. | Test conflicts at each write, archive interruption, disk full, process death and selective rollback without clobbering later edits. |
| P1 | A checkpoint after tool activity leads to review. Reconciliation of ambiguous commits is manual. | Kill and restore an installed app around every approval and commit. Confirm no side effect can replay automatically. |
| P2 | Search uses up to three queries and three fetched pages. Extraction and topic matching are heuristic. Exact citation support is stricter than semantic entailment. | Evaluate recall on non-English articles, time zones, regional dates, duplicate syndicated stories and contradictory timelines. |
| P2 | Skills use metadata, lexical relevance, ordered dependencies, explicit grants and bounded instruction excerpts. Version migration and semantic equivalence are not automatic. | Test large catalogs, compatible upgrades, conflicting imports, collisions, prompt injection and memory use. |
| P2 | Memory conflict resolution recognizes selected preference keys. Secret detection is heuristic. Conversation summaries consist of recurring topics and operation counts. | Test project switching, encrypted storage requirements, deletion and credential redaction on representative data. |
| P2 | Performance on physical devices, background battery use, actual provider quotas, live external calls and complete UI workflows are NOT TESTED. | Profile representative phones and run consented live tasks with measured usage and latency. |
