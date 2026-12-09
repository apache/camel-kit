# Contributing to Camel-Kit

Thank you for your interest in contributing to Camel-Kit! This document provides guidelines and information for contributors.

> **Note:** Camel-Kit is heavily inspired by [GitHub Spec-Kit](https://github.com/github/spec-kit). When contributing, we encourage you to explore the spec-kit project to understand the design philosophy that guides this project. The spec-kit team's innovative work on spec-driven development with AI assistants has been foundational to our approach.

## Table of Contents

- [Code of Conduct](#code-of-conduct)
- [Getting Started](#getting-started)
- [Development Setup](#development-setup)
- [Project Structure](#project-structure)
- [How to Contribute](#how-to-contribute)
- [Pull Request Process](#pull-request-process)
- [Coding Standards](#coding-standards)
- [Testing](#testing)
- [Documentation](#documentation)
- [Security](#security)
- [Adding New Skills](#adding-new-skills)
- [Release Process](#release-process)

## Code of Conduct

This project follows the [Apache Software Foundation Code of Conduct](https://www.apache.org/foundation/policies/conduct.html). Please be respectful and constructive in all interactions.

## Getting Started

### Prerequisites

- Java 21 or higher for Kit, its plugin, Knowledge, and the full reactor
- [JBang](https://www.jbang.dev/) (for running the CLI)
- Maven 3.9+ (included via Maven Wrapper)
- Git

### Fork and Clone

1. Fork the repository on GitHub
2. Clone your fork:
   ```bash
   git clone https://github.com/YOUR_USERNAME/camel-kit.git
   cd camel-kit
   ```
3. Add upstream remote:
   ```bash
   git remote add upstream https://github.com/apache/camel-kit.git
   ```

## Development Setup

### Building the Project

```bash
# Portable build of all modules using Maven Wrapper
./mvnw clean install

# CI always certifies packaged Ship payloads on Linux; reproduce it locally on a Linux host
./mvnw -B -Plinux-ship-certification clean install

# Run CLI using JBang (from jbang-catalog.json)
jbang camel-kit@. --help

# Or run directly from the main JBang script
jbang kit/camel-kit-main/src/main/jbang/main/CamelKit.java --help

# Run tests
./mvnw test

# Package for distribution
./mvnw package

# Install locally (after build)
./mvnw install
jbang app install --force camel-kit@./
```

### IDE Setup

For IntelliJ IDEA or Eclipse:
1. Import as Maven project
2. Use Aesh command annotations; no annotation processor is required
3. Set JDK 21 or higher as project SDK

CLI commands use Aesh's one-shot argv runtime. Keep error output on stderr, return 2 for invalid usage before
performing side effects, and keep service/controller logic independent of parsing. `camel.cli.version` pins
the Camel JBang plugin host; `camel.main.version` continues to select the generated integration runtime.
The current plugin build targets the Camel 4.25.0-SNAPSHOT host with Aesh 3.19.3 and requires Java 21 or later.
Kit and Knowledge also require Java 21 or later. CI covers Java 21 and 25, including the plugin. The plugin cannot load in older Picocli hosts.

## Project Structure

The root [README](README.md) introduces both products. `kit/` contains the CLI,
agent skills, graph, Ship resolver and JBang plugin. `knowledge/` contains the
standalone MCP server, schema, embedding provider, indexer and reviewed index.
`docs/` is the shared Antora component. The root `pom.xml` is their independently
versioned parent and aggregator; product POMs own their versions and dependencies.

Java packages use `org.apache.camel.kit`; all current Maven modules use
`org.apache.camel`. `distribution.properties` retains Kit's exact distribution
pins, including the selected Knowledge runner coordinates. Its Maven mirrors are
in `kit/pom.xml`; update them with `python3 tools/sync_distribution_mirrors.py`.

```bash
./mvnw -B -N install  # install the shared parent once
./mvnw -B -f kit/pom.xml clean install
./mvnw -B -f knowledge/pom.xml clean install
```

The root command installs the shared parent. Each product command builds that
product and all its modules, without building the other product.
Normal builds use the committed knowledge index; rebuilding is an explicit task.

## How to Contribute

### Types of Contributions

1. **Bug Reports** - Open an issue describing the bug
2. **Feature Requests** - Open an issue describing the feature
3. **Documentation** - Improve docs, fix typos, add examples
4. **Code** - Fix bugs, implement features, improve tests
5. **New Commands** - Add new slash commands for AI assistants
6. **Templates** - Enhance constitution, design patterns, or command templates

### Issue Guidelines

Before opening an issue:
1. Search existing issues to avoid duplicates
2. Use the appropriate issue template
3. Provide clear reproduction steps for bugs
4. Include relevant version information
5. **Never** report a suspected security vulnerability in a public issue or pull request — follow [SECURITY.md](SECURITY.md)

### Branch Naming

- `feature/description` - New features
- `fix/description` - Bug fixes
- `docs/description` - Documentation changes
- `command/command-name` - New slash commands
- `template/template-name` - Template enhancements

## Pull Request Process

### Before Submitting

1. **Sync with upstream:**
   ```bash
   git fetch upstream
   git rebase upstream/main
   ```

2. **Run tests:**
   ```bash
   ./mvnw test
   ```

3. **Build the project:**
   ```bash
   # Portable build
   ./mvnw clean install

   # CI always certifies packaged Ship payloads on Linux; reproduce it locally on a Linux host
   ./mvnw -B -Plinux-ship-certification clean install
   ```

4. **Test the CLI:**
   ```bash
   jbang camel-kit@. init
   ```

### Submitting

1. Create a descriptive PR title
2. Fill out the PR template
3. Link related issues
4. Request review from maintainers

### PR Checklist

- [ ] Tests pass locally
- [ ] Linting passes
- [ ] Documentation updated (if applicable)
- [ ] CHANGELOG.md updated (for significant changes)
- [ ] Commit messages are clear and descriptive

## Coding Standards

### Java Style

- Follow standard Java conventions
- Use meaningful variable and method names
- Maximum line length: 120 characters
- Prefer composition over inheritance
- Follow SOLID principles

### Code Example

```java
package org.apache.camel.kit.command;

import org.aesh.command.CommandDefinition;
import org.apache.camel.kit.command.CliCommand;
import org.aesh.command.option.Argument;

/**
 * Command to process a route specification.
 */
@CommandDefinition(
    name = "route",
    description = "Process a route specification"
)
public class RouteCommand extends CliCommand {

    @Argument(index = "0", required = true, description = "Name of the route")
    private String routeName;

    @Override
    public Integer call() {
        // Implementation here
        return 0;
    }
}
```

### Template Style (Markdown)

- Use clear headings and structure
- Include examples for all features
- Use tables for structured information
- Add comments for complex sections

## Testing

### Running Tests

```bash
# Run all tests
./mvnw test

# Run tests for specific module
./mvnw test -pl kit/camel-kit-core

# Run with verbose output
./mvnw test -X

# Run specific test class
./mvnw test -Dtest=CatalogServiceTest
```

### Writing Tests

```java
package org.apache.camel.kit.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CatalogServiceTest {

    @Test
    void testGetLatestCamelVersion() {
        CatalogService service = new CatalogService();
        String version = service.getLatestCamelVersion();

        assertNotNull(version);
        assertTrue(version.startsWith("4."));
        assertEquals(3, version.split("\\.").length);
    }

    @Test
    void testSearchComponents(@TempDir Path tempDir) {
        // Setup test
        CatalogService service = new CatalogService();

        // Test search
        var results = service.searchComponents("kafka");
        assertFalse(results.isEmpty());
    }
}
```

### Test Categories

1. **Unit Tests** - Test individual classes and methods
2. **Integration Tests** - Test CLI command execution
3. **Template Tests** - Verify template generation and validation

## Documentation

### Where to Document

| Type | Location |
|------|----------|
| User documentation | `docs/user-guide.md` |
| Command reference | `docs/commands.md` |
| Architecture (skills, MCP) | `docs/architecture.md` |
| API documentation | Docstrings in code |
| Change log | `CHANGELOG.md` |
| Security model and threat model | `docs/security-model.md` (prose, canonical) and `docs/security-model.yaml` (derived sidecar) |

### Documentation Style

- Use clear, concise language
- Include code examples
- Add screenshots for visual features
- Keep documentation up-to-date with code

## Security

### Reporting Vulnerabilities

Do not report a suspected vulnerability in a public issue, pull request or discussion. Follow the private Apache
Software Foundation process described in [SECURITY.md](SECURITY.md).

### Security-Sensitive Changes

[`docs/security-model.md`](docs/security-model.md) is the project's security model and threat model: who is trusted,
where the trust boundaries sit, which properties Camel-Kit claims and disclaims, and how reports are triaged. Its
§4.12 lists the changes that require a revision. In practice, update the model (and regenerate
`docs/security-model.yaml`) in the same PR when you:

- add or change a parser or input format in `camel-kit-graph`, or any CLI command that reads external content;
- change the Ship tree policy, expression gate, secret scan, resolver, worker launch flags or oversight defaults;
- add or change a generated harness asset that grants permissions (allow-lists, hooks, guard policies, MCP
  auto-approval lists) or a worker definition's tool list;
- add a remote repository or coordinate to `distribution.properties`, or change how downloads are verified;
- change a trust statement in `skills/shared/context-authority.md`, `skills/shared/iron-laws.md` or
  `skills/shared/camel-security-checklist.md`.

Reviewers of such PRs should check the change against the model's §4.8 (claimed properties) and §4.9 (disclaimed
properties) before approving.

## Adding New Skills

Skills are markdown instruction files that guide AI agents. To add a new skill:

### 1. Create Skill Directory

Create a new directory in `kit/camel-kit-core/src/main/resources/skills/`:

```
skills/camel-{name}/
├── SKILL.md              # Skill manifest with YAML frontmatter
└── guides/               # Instruction files loaded on demand
    ├── main-guide.md
    └── helper-guide.md
```

### 2. Write SKILL.md

```markdown
---
name: camel-{name}
description: Brief description with trigger keywords for AI agent discovery
user_invocable: false
---

# /camel-{name}

> One-line description

## Guides

| Guide | When to Load | Purpose |
|-------|-------------|---------|
| `guides/main-guide.md` | Always | Primary instruction guide |
| `guides/helper-guide.md` | When X | Conditional reference guide |
```

### 3. Write Guide Files

Each guide in `guides/` is a self-contained markdown file loaded by the agent when the skill is active. See existing skills for examples.

### 4. Register the Skill

List the skill directory name in `skillTrees` in the owning pack’s `META-INF/camel-kit/packs/<pack-id>/pack.yaml`.
Register every core skill under `skills` in the [workflow manifest](kit/camel-kit-core/src/main/resources/workflow/camel-kit-workflow.yaml). The comments above
that section explain how to choose its status. Match the source `user_invocable` value in `SKILL.md`.

- For a public skill, register its command with `user_facing: true` and `generated_stub: true`. Set
  `generated_command` to that name, document it in
  [the command reference](docs/commands.md#slash-commands), and check its entry point on all eight targets.
- For an internal skill, set `generated_command: null` and reference its instructions or guides from the caller.

Skills contributed by a pack use the [pack descriptor](docs/modules/ROOT/pages/contributing.adoc#skill-packs).

### 5. Add Agent Traits (Optional)

If the skill benefits from agent-specific optimizations (parallel dispatch, tool-specific guidance, state management), add trait files:

```
templates/traits/{agent}/{skill-name}.append.md          # SKILL.md-level trait
templates/traits/{agent}/{skill-name}/{guide-name}.append.md  # Guide-level trait
```

Traits are appended to the corresponding skill files during `camel-kit init` with idempotent sentinels. Each trait should contain instructions specific to that agent's tools and capabilities — not generic content that belongs in the shared skill.

No code registration is required for a new trait file. `TraitApplicator` applies SKILL.md-level traits for workflow skills and discovers guide-level traits from the shipped `.append.md` files under each `templates/traits/{agent}/{skill-name}/` directory.

`ShippedAssetStructureTest` verifies both sides of the contract: trait files must target existing shipped skills or guides, and every shipped trait must appear in generated output for the production generator of its agent.

See [Architecture Guide](docs/architecture.md#agent-traits) for details on the trait system.

## Release Process

### Version Numbering

We follow [Semantic Versioning](https://semver.org/):
- MAJOR: Breaking changes
- MINOR: New features (backward compatible)
- PATCH: Bug fixes (backward compatible)

### Distribution Version Updates

`distribution.properties` is the source of truth for distribution and compatibility
versions. Edit the reviewed values there, then synchronize the few literals Maven needs
while constructing its model:

```bash
./tools/sync_distribution_mirrors.py
./tools/sync_distribution_mirrors.py --check
```

The helper is idempotent, performs no network lookup, and does not certify a version or
replace the compatibility evidence required for a release.

### Release Steps

Follow [Independent Camel Kit releases](docs/releasing.md) for parent, Kit, Knowledge
and index publication. Product releases require a released shared parent; each has
its own version and tag. Kit adopts a Knowledge runner through an explicit tested
pin update. Index publication is maintainer-triggered, after review and validation.


## [0.2.0] - 2024-01-20

### Added
- New feature description

### Changed
- Changed feature description

### Fixed
- Bug fix description

### Deprecated
- Deprecated feature description
```

## Getting Help

- **Questions**: Open a GitHub Discussion
- **Bugs**: Open a GitHub Issue
- **Chat**: Join Apache Camel community channels

## Recognition

Contributors are recognized in:
- GitHub contributors page
- CONTRIBUTORS.md file (for significant contributions)
- Release notes

Thank you for contributing to Camel-Kit!
