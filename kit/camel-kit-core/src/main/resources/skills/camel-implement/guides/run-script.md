# Camel Main run script

Read `camel.cli` from `.camel-kit/config.properties`. Old workspaces use the JBang template.
Select one template for Main. Keep the existing Maven build for Spring Boot and Quarkus.

## Camel Launcher

Use this block when `camel.cli=launcher`. Set `CAMEL_KIT_LAUNCHER` to the operator-selected distribution
script if it is outside PATH or another `camel` is on PATH. Keep the version check in every generated script
and repeat it for the environment probe. An unavailable executable or a different version blocks verification.
A Launcher runs its own fixed version. Never pass the JBang version-selection flag or switch executables on failure.

```bash
#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
launcher="${CAMEL_KIT_LAUNCHER:-camel}"
expected='{project.camelVersion}'
probe=$(mktemp)
trap 'rm -f "$probe"' EXIT
if ! actual=$(JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:-} -XshowSettings:properties" "$launcher" --version 2>"$probe"); then
  echo "Camel Launcher version check failed at $launcher. Set CAMEL_KIT_LAUNCHER." >&2
  exit 1
fi
if grep -Eq 'sun[.]java[.]command = main[.]CamelJBang --version$' "$probe"; then
  echo "$launcher runs Camel through JBang. Set CAMEL_KIT_LAUNCHER to the Launcher distribution script." >&2
  exit 1
fi
rm -f "$probe"
if [[ "$actual" != "$expected" ]]; then
  echo "Expected Camel $expected, got $actual from $launcher. Set CAMEL_KIT_LAUNCHER." >&2
  exit 1
fi
exec "$launcher" run \
  "{route-file-1}.camel.yaml" "{route-file-N}.camel.yaml" \
  "{xslt-file-1}.xsl" "{xslt-file-N}.xsl" \
  --properties=application.properties
```

Expand every route and XSL argument as described below. On Windows invoke the corresponding
`camel.bat` with separate arguments. For PowerShell use `& $env:CAMEL_KIT_LAUNCHER --version`
and compare the successful result with the project version before `run`.

## JBang


**Context variables:** `MODULE_NAME`, `MODULE_DIR`, `CAMEL_VERSION` (`project.camelVersion` from
`.camel-kit/config.properties`), `ROUTE_FILES` (every module `.camel.yaml` file), `XSL_FILES` (every module XSLT
DataMapper file).

---

## Mandatory Rules for run.sh

| Rule | Detail |
|------|--------|
| JBang alias | Use `jbang camel@apache/camel run` -- **NOT** `org.apache.camel:camel-jbang:VERSION:runner` (non-existent Maven artifact) and **NOT** bare `camel run` (requires global install) |
| Camel version | Pass `--camel-version={project.camelVersion}` so the script runs the version the project was designed against. Without it the alias runs the Camel version its own script defaults to, which can differ from `project.camelVersion` |
| Route files | List every file in `ROUTE_FILES` in the single `camel run` command |
| XSL files | List every file in `XSL_FILES` in the same command; omit XSL arguments only when the list is empty |
| Properties | Pass via `--properties=application.properties` |

## run.sh Template

Adapt to actual file names:

```bash
#!/bin/bash
# ============================================
# Run Script for {MODULE_NAME}
# ============================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

jbang="${CAMEL_KIT_JBANG:-jbang}"
if ! command -v "$jbang" &>/dev/null; then
  echo "ERROR: jbang not found. Install from https://www.jbang.dev/installation/" >&2
  exit 1
fi

echo "Starting {MODULE_NAME} integration..."
"$jbang" camel@apache/camel run \
  {route-file-1}.camel.yaml {route-file-N}.camel.yaml \
  {xslt-file-1}.xsl {xslt-file-N}.xsl \
  --camel-version={project.camelVersion} \
  --properties=application.properties
```

Replace `{project.camelVersion}` with the literal core version in the active profile. For a migration read
`camelVersion` from `{COMMAND_PREFIX} target --migration`. Keep the full version including its qualifier.

Expand `ROUTE_FILES` and `XSL_FILES` completely and remove the illustrative `-1`/`-N` placeholders. Never reduce the
script to the active flow. Pass each file path as a separate quoted argument. When `XSL_FILES` is empty, omit that
continued line entirely.

Make it executable:

```bash
chmod +x {MODULE_DIR}run.sh
```

**File location:** Use `MODULE_DIR` for file location.
