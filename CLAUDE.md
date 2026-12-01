# Camel-Kit

@AGENTS.md

AI-agent workflows for the full Apache Camel integration lifecycle. The product is
the **skills** — Markdown instruction files that guide AI coding agents — plus a Java
CLI that installs them into user workspaces. Repo: `camel-kit`.
The standalone Knowledge MCP server lives in `knowledge/` with an independent version line.
The root POM is a shared parent and aggregator; Antora lives in root `docs/`.
Java packages use `org.apache.camel.kit`; Maven group IDs use `org.apache.camel`.

## Module map

| Module | What lives here |
|--------|----------------|
| `kit/camel-kit-main` | JBang entry point (`src/main/jbang/main/CamelKit.java`) |
| `kit/camel-kit-core` | CLI commands, config, init/trait machinery; all skills + templates resources |
| `kit/camel-kit-graph` | Project graph analysis with built-in parsers and migration parsers selected by the distribution catalog |
| `kit/camel-kit-ship-resolver` | Classloader-isolated Maven Resolver for Ship evidence |
| `kit/camel-jbang-plugin-kit` | Published fat JAR. It redistributes the runtime dependencies of core and graph. The host provides Camel JBang, Aesh and JLine. |

| `knowledge/` | Knowledge schema, embedding, indexer, index data and standalone MCP server |

`camel-kit-dispatch/` exists on disk but is **not in the Maven reactor** — do not
build or reference it. `camel-kit-worktrees/` and `target/` are scratch.

Records are used in this codebase (`WorkflowManifest`, `InitContext`, …) and are fine.

## Skills authoring

Location: `kit/camel-kit-core/src/main/resources/skills/{skill-name}/`

Selected skill packs are assembled at build time. Under `src/main/resources/` in the core module,
`workflow/camel-kit-workflow.yaml` declares the core skills and their dependencies.
`META-INF/camel-kit/packs/core/` holds the core step descriptor and its instructions. Keep named step markers in
stage skills such as `camel-validate/SKILL.md`. Edit the bound pack resource to change its instructions.

Pipeline (user-invocable):
`/camel-start` → `/camel-brainstorm` or `/camel-migrate` → `/camel-plan` →
`/camel-execute` → `/camel-validate <PIPELINE_ID>`

Utilities: `/camel-ship`, `/camel-knowledge`, `/camel-debug`, `/camel-citrus`, `/camel-prototype`

Internal (not user-invocable): `camel-design`, `camel-implement`, `camel-verify`,
`camel-test`

Rules:
- Each skill: `SKILL.md` manifest + `guides/` loaded on demand.
- **Never hardcode versions** — reference `distribution.properties` (repo root;
  single source of truth for all version pins, copied into the JAR).
- `skills/shared/` guides feed multiple skills — check every caller before editing.
- List skill directories in the owning pack descriptor’s `skillTrees`. Register core skills in the workflow manifest. Verify generated
  entry points across all eight agents and document public core skills in `docs/commands.md`.
- Agent traits: `templates/traits/{agent}/{skill}.append.md` — no code registration
  needed. `ShippedAssetStructureTest` enforces the contract; run it after any
  skill/template/trait change.

Governance:
- `docs/constitution.md` — 8 non-negotiable rules for every generated route.
- `skills/shared/iron-laws.md` — 7 iron laws. Skill changes must not contradict them.
- Record every architectural decision, including rejected alternatives. Never reference
  internal architecture decision documents in public PRs/issues.

## Security model

- `SECURITY.md` — how to report a vulnerability (private ASF process). An agent that discovers or is handed a
  suspected vulnerability MUST NOT open a public issue, PR, discussion or mailing-list post about it — point the
  user to `SECURITY.md` and stop.
- `docs/security-model.md` — who is trusted, where the trust boundaries sit, what counts as a Camel-Kit
  vulnerability, and the closed set of triage dispositions. Use it when triaging a report or reviewing a
  security-sensitive PR. `docs/security-model.yaml` is the derived machine-readable index; regenerate it whenever
  the prose changes.
- A change that moves a boundary the model describes — a parser or input format in `camel-kit-graph`, Ship tree,
  expression, secret-scan or resolver policy, worker launch flags, generated allow-lists, hooks or guard policies,
  MCP coordinates or repositories in `distribution.properties`, or a trust statement in `skills/shared/` — must
  update `docs/security-model.md` in the same PR (its §4.12 lists the triggers).

## Graph module

- Implement migration parsers with the versioned `MigrationParser` interface. Register each one as a
  `provider/<id>` entry in its pack descriptor. See the worked example in `docs/modules/ROOT/pages/contributing.adoc`.
- Register migration graph schemas and summaries with `GraphTypeAdapter` in the pack catalog. Keep legacy type aliases with their owner.
- Parser test data: `src/test/resources/{platform-name}/`.

## Definition of done

Work is finished only when all of these hold:

1. `./mvnw test -B` passes in every touched module; `./mvnw clean install -B` from
   root when changes span modules or touch skills/templates/`distribution.properties`.
   When a bundled runtime dependency changes, review the POM license declarations and version-pinned supplemental terms in the module's `src/main/legal/`.
   At `prepare-package`, `tools/BundleLicenses.java` assembles these with the licensing files from the runtime JARs.
   After a full build, run `python3 tools/verify_bundle_licenses.py` and, for the plugin, `python3 tools/verify_installed_plugin.py`.
2. `./mvnw -Psourcecheck validate -B` passes (CI format gate).
3. Skill/template/trait change: `ShippedAssetStructureTest` passes.
4. New user-invocable skill: verify generated entry points for all eight agents and the command reference.
5. No hardcoded versions where `distribution.properties` should be referenced.
6. `docs/` updated as needed; `CHANGELOG.md` for significant changes.
7. Architectural decision documentation is updated as required.
8. Independent releases follow `docs/releasing.md`; never deploy the whole reactor for a product release.
9. Nothing was skipped, disabled, or weakened to get green — if a check fails, report
   the output rather than claiming done.
10. Security-relevant change (see §4.12 of `docs/security-model.md`): the security model and its
   `docs/security-model.yaml` sidecar are updated.
