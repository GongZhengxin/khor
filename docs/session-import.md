# Importing agent sessions

The GUI and `khor import` read the catalog on the selected machine. Opening
the sidebar reads its snapshots and refreshes stale or unqueried detected
sources. A manual refresh also asks explicitly registered providers. The
ACP path uses `initialize` and paginated `session/list`. Discovery never
creates, loads or resumes a conversation. For bundled registry entries,
catalog discovery and preview use npx in offline, no-install mode. A cold
cache with a supported local history can still yield read-only rows.
Authentication and post-initialize list failures stay visible. Explicit
session creation uses the ordinary launch policy.

Claude, Codex and DeepSeek Harness also have native history readers. When the
corresponding CLI or adapter launcher is missing, a recognized local store
can supply a read-only catalog. If the provider lists sessions but lacks
read-only replay, a matching built-in launch can use a local transcript.
A custom command cannot select another provider's reader by name alone.

## Admission

| Source evidence | Import sidebar |
| --- | --- |
| Already listed in Khor, including a proven launch alias or owned terminal | Shown as already present, duplicate import disabled |
| Archived | Omitted |
| Eligible ended session with explicit original import offered by the source | Import original |
| Other session with a qualified reader, including a running session | Preview and import read-only |
| Neither an import offer nor a reader | Listed with selection disabled |

Opening a preview reads the transcript without adding a persistent row.
Selecting a row also leaves the session list untouched. Confirming a read-only
import publishes an observation. No automatic fork or takeover takes place.
A provider can separately offer a fork to an explicit CLI request.

Absence from a process scan is never proof that a session is unhosted. ACP v1
does not provide a universal host-occupancy query. For the audited Codex and Claude pins, the launch and the agent's
reported name and version must match. The execution home must witness the
original writer or process and prove its release before offering adoption.
See [the lifecycle checks](code-quality/RC43-ACP-ACCEPTANCE.md). Existing
positive lifecycle evidence and Journal reservations remain authoritative. Consequently, a
provider may list history yet offer no admissible import action. Optional
archive/fork support is not inferred from its brand or protocol suffix.

Identity comprises the source machine, registered launch and complete native
session ID. Titles are display text. Identical proven launch aliases deduplicate;
different native IDs with the same title remain separate. Provider archive
filtering and action eligibility are checked again at apply time.

Importing an eligible original publishes an observation row. Its first
open rechecks the source and uses the existing epoch-fenced recovery path.
Older observations without the explicit adoption field remain read-only.
A branch calls the provider's `session/fork` and requires a different native
ID. No text-only clone or resume of the original substitutes for fork.
The fork intent is removed from saved startup context: subsequent opens resume
the new branch rather than forking its parent again.

## Retries and transport

The browser commits a bounded IndexedDB caller token before sending an action.
The execution machine holds a cross-process action lock and preserves the
exact request/result under `.khor/import-actions`. A lost result retries the
same token, including after reload. An uncertain started action is refused
instead of creating another branch. These receipts are not session authority;
Journal identity and recovery fences still decide execution ownership.

IPC and authenticated QUIC route to the specified execution home. Incoming
requests cannot forward themselves to another machine. Mutations never use
0-RTT. Catalog caches are local metadata, not synced provider histories.

CLI examples:

```sh
khor import --machine MacLab
khor import --machine MacLab --refresh dsh
khor import --machine MacLab --agent my-agent native-session-id
khor import --machine MacLab --agent my-agent --fork native-session-id --token unique-retry-token
```

## Isolated verification

The `gui` Quality job runs `npm run session-import-environment` from
`apps/gui` after building the frontend and the debug `bridge` and `khor`
binaries. The script uses Playwright Chromium by default. Set
`IMPORT_ENGINE=webkit` to use an installed Playwright WebKit browser.

Each profile has an isolated home, executable search path and Khor store.
On Windows the fixtures install npm command shims outside the initial PATH.
The browser sends real requests to the Rust bridge. Only vendor inputs are
synthetic. The test checks the following profiles.

| Profile | Evidence |
| --- | --- |
| Empty | No detected agents or fabricated sessions |
| Desktop histories | Claude JSONL, concatenated Codex Zstandard frames and DSH v4 history without a CLI or npm |
| CLI without npx | Codex executable detected, local history readable without launching the CLI |
| Adapters | ACP read, native fallback for list-only Codex and a list-only provider with no reader |
| Custom registration | An executable outside the known inventory registered through `khor agents add` |
| Faults | Authentication refusal, disconnect, concurrent admission and retry with the same source |

The wire tests round-trip read requests for both ordinary journals and
read-only caches, including a first read without a generation.
For each readable source the test opens a preview, checks the message body,
confirms the batch, restarts the bridge and opens the saved row in a fresh
browser context. It checks the original bytes, request log and the disabled
duplicate action. These fixtures do not exercise vendor sign-in, vendor
desktop binaries, or writable recovery.

Verification is in `acp/tests/session_catalog.rs`, Node import policy and
source-identity tests, `node/tests/session_import_wire.rs`, existing recovery
fence regressions, and the real App Lab's `session-import` interaction checks.
The Lab includes unavailable DSH/unknown-owner examples rather than inventing
optional capabilities for those agents.

Permanent regression checks run in the main Quality workflow: `node-native`
checks ACP catalog/fork, source identity, lifecycle fences and resident IPC/QUIC;
`mac-updates` checks the actual macOS subprocess identity/cancellation boundary;
`developer-lab` exercises the real import UI in Chromium and WebKit; `gui`
retains shared dialog geometry, gestures, focus and observation regressions.
The feature-branch workflow was retired after these checks moved into Quality.
