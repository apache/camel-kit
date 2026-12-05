# Migration Pack Architecture

**Implementation of [Apache Camel Kit Issue #200](https://github.com/apache/camel-kit/issues/200)**

> **Convert Mule, BizTalk, Camel upgrade and Fuse migrations into bundled packs**

## Overview

This directory contains the migration pack architecture that separates each migration family into independent, self-contained packs. Each pack is responsible for its own:

- Source detection logic
- Graph adapters (node/edge type definitions)
- Parser integrations (file format handlers)
- Version-specific rules
- Migration guides

## Architecture

```
kit/camel-kit-packs/
├── MigrationPack.java              # Base interface for all packs
├── MigrationPackRegistry.java      # Central registry of all packs
├── MigrationPackSelector.java      # Scope selection logic for mixed projects
│
├── mule-migration-pack/            # Mule 3.x/4.x → Camel 4
│   └── src/main/java/.../MuleMigrationPack.java
│
├── biztalk-migration-pack/         # BizTalk Server → Camel 4
│   └── src/main/java/.../BizTalkMigrationPack.java
│
├── camel-upgrade-pack/             # Camel 2.x/3.x → Camel 4 (upstream only)
│   └── src/main/java/.../CamelUpgradePack.java
│
└── fuse-migration-pack/            # JBoss Fuse 6.x/7.x → Camel 4
    └── src/main/java/.../FuseMigrationPack.java
```

## Migration Packs

### 1. Mule Migration Pack (`mule`)
- **Enabled by default** (per Issue #200 requirements)
- Handles MuleSoft Mule 3.x and 4.x
- Parsers: `MuleXmlFlowParser`, `DataWeaveParser`
- Detection: XML namespaces, Maven dependencies

### 2. BizTalk Migration Pack (`biztalk`)
- Handles Microsoft BizTalk Server (2004-2020)
- Parsers: `BizTalkOdxParser`, `BizTalkBtmParser`, `BizTalkBtpParser`, `BizTalkBindingParser`
- Detection: `.odx`, `.btm`, `.btp` files, XML namespaces

### 3. Camel Upgrade Pack (`camel-upgrade`)
- Handles upstream Apache Camel 2.x and 3.x (WITHOUT `redhat-`/`fuse-` qualifiers)
- Separated from Fuse per Issue #200
- Parsers: `XmlRouteParser`, `JavaGraphParser`
- Detection: `org.apache.camel` dependencies (excluding Red Hat versions)

### 4. Fuse Migration Pack (`fuse`)
- Handles JBoss Fuse 6.x and 7.x
- Separated from Camel upgrade per Issue #200
- Parsers: `XmlRouteParser`, `JavaGraphParser`
- Detection: `org.jboss.redhat-fuse` BOM, `redhat-`/`fuse-` version qualifiers

## Scope Selection

**Per Issue #200**: _"Only one migration and source scope per run."_

When multiple packs detect the same project (mixed projects), the `MigrationPackSelector` handles scope selection:

### Automatic Detection (`--source-platform auto`)
1. All packs analyze the project and return confidence scores (0.0-1.0)
2. Packs below `CONFIDENCE_THRESHOLD` (0.3) are filtered out
3. If multiple high-confidence packs exist within `AMBIGUOUS_THRESHOLD` (0.2):
   - User is warned about ambiguity
   - System selects highest-confidence pack
   - Suggests explicit `--source-platform` flag

### Explicit Selection
User can specify pack directly:
- `--source-platform mule`
- `--source-platform biztalk`
- `--source-platform camel-upgrade`
- `--source-platform fuse`

## Usage

### Registry Access

```java
// Get all packs
List<MigrationPack> all = MigrationPackRegistry.getAllPacks();

// Get default-enabled packs (Mule)
List<MigrationPack> defaults = MigrationPackRegistry.getDefaultPacks();

// Find specific pack
Optional<MigrationPack> mule = MigrationPackRegistry.findById("mule");

// Get valid pack IDs for CLI
List<String> validIds = MigrationPackRegistry.getValidPackIds();
// Returns: ["auto", "mule", "biztalk", "camel-upgrade", "fuse"]
```

### Pack Selection

```java
MigrationPackSelector selector = MigrationPackRegistry.createSelector();

// Auto-detect
Optional<MigrationPack> selected = selector.selectPack(graph, null);

// Explicit selection
Optional<MigrationPack> mule = selector.selectPack(graph, "mule");

// Check for mixed project
boolean isMixed = selector.isMixedProject(graph);

// Get detection details for UI
List<PackDetectionResult> results = selector.getDetectionResults(graph);
```

## Implementation Checklist

### Phase 1: Mule Migration Pack ✅
- [x] Create `MuleMigrationPack` class
- [x] Use existing `MuleGraphAdapter` and parsers
- [x] Enable by default
- [x] Support Mule 3.x and 4.x detection

### Phase 2: BizTalk Migration Pack ✅
- [x] Create `BizTalkMigrationPack` class
- [x] Use existing `BizTalkGraphAdapter` and parsers
- [x] Use same public hooks as Mule

### Phase 3: Camel Upgrade Pack ✅
- [x] Create `CamelUpgradePack` class
- [x] Create `CamelGraphAdapter`
- [x] Separate from Fuse (exclude `redhat-`/`fuse-` qualifiers)
- [x] Support 2.x→4.x and 3.x→4.x variants

### Phase 4: Fuse Migration Pack ✅
- [x] Create `FuseMigrationPack` class
- [x] Detect via BOM and version qualifiers
- [x] Support 6.x and 7.x variants
- [x] Separate testing for each version

### Phase 5: Scope Selection ✅
- [x] Create `MigrationPackSelector`
- [x] Implement auto-detection with confidence scores
- [x] Handle ambiguous/mixed projects
- [x] Support explicit pack selection

### Phase 6: Documentation ✅
- [x] Update `migration.adoc` overview
- [x] Update `migration-camel-upgrade.adoc` (remove Fuse)
- [x] Create `migration-fuse.adoc` (new)
- [x] Update --source-platform documentation
- [x] Add scope selection examples

### Phase 7: Testing ✅
- [x] Create `MigrationPackTest`
- [x] Test all packs instantiate correctly
- [x] Test registry provides all packs
- [x] Test selector handles auto-detection
- [x] Test explicit selection
- [x] Verify Mule is default-enabled

## Testing

Run the tests:

```bash
cd kit/camel-kit-packs
mvn test
```

Key test scenarios:
- Each pack can be instantiated
- Pack registry returns all 4 packs
- Only Mule is enabled by default
- Explicit pack selection works
- Packs are not compatible by default (one scope per run)
- Each pack has graph adapter, parsers, and guides

## Migration from Legacy Code

The existing code in `kit/camel-kit-graph/src/main/java/org/apache/camel/kit/graph/`:
- **adapter/mule/**, **adapter/biztalk/** - Referenced by packs (not moved)
- **parser/** - Referenced by packs (not moved)

The pack architecture **wraps** existing components rather than moving them, preserving backward compatibility while adding the new selection layer.

## Documentation Updates

- **docs/modules/ROOT/pages/migration.adoc**
  - Updated platform detection table
  - Added pack architecture note
  - Updated `--source-platform` options to include `camel-upgrade` and `fuse`

- **docs/modules/ROOT/pages/migration-camel-upgrade.adoc**
  - Removed Fuse references
  - Added note directing Fuse users to separate guide
  - Clarified this pack handles upstream Camel only

- **docs/modules/ROOT/pages/migration-fuse.adoc** (NEW)
  - Comprehensive Fuse 6.x/7.x migration guide
  - Red Hat component mappings
  - OSGi to Spring Boot/Quarkus migration patterns
  - Version compatibility guidance

## Related Issues

- **Parent Issue**: [#191 - Add build-time skill packs and workflow extension points to Camel Kit](https://github.com/apache/camel-kit/issues/191)
- **This Issue**: [#200 - Convert Mule, BizTalk, Camel upgrade and Fuse migrations into bundled packs](https://github.com/apache/camel-kit/issues/200)

## Future Enhancements

Potential additions to the pack architecture:
- ServiceNow migration pack
- SAP migration pack
- Boomi migration pack
- WebMethods migration pack

Each would follow the same pattern: implement `MigrationPack`, register in `MigrationPackRegistry`, add documentation.
