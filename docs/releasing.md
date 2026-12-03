# Independent Camel Kit releases

The repository contains three Maven release targets and a separate index-data release.
Run all commands below from the repository root with `./mvnw`.

| Target | POM | Final tag | Scope |
|---|---|---|---|
| Shared parent | `pom.xml` | `camel-kit-parent-X.Y.Z` | Parent POM only (`-N`) |
| Kit | `kit/pom.xml` | `camel-kit-X.Y.Z` | Kit and its modules |
| Knowledge | `knowledge/pom.xml` | `camel-kit-knowledge-X.Y.Z` | Knowledge code; excludes index data |
| Index | `knowledge/index/src/main/resources/` | `knowledge-index-v2-YYYY.MM.DD-HHMMSS` | Validated ZIP and manifest |

Versions and release schedules are independent. A product release must reference an
already published, released `org.apache.camel:camel-kit-parent` version. A parent
release does not change either product version. A Knowledge release does not update
Kit's server pin automatically.

## Prepare a Maven release

Use JDK 21 or later for every release target; the release and snapshot workflows use JDK 21.
Kit release validation rejects snapshot, timestamped snapshot, and prerelease Camel CLI host pins.
Set `camel.cli.version` in `distribution.properties` to a tested released Aesh-based Camel host
(4.24.0 or later), synchronize the Maven mirror, and run the hosted compatibility suite before staging.
Development builds may use snapshot versions of the host and the Camel MCP runner. Before staging Kit, set
`camel.mcp.version` to the tested release in Maven Central and update `camel-mcp-version` in `docs/antora.yml`.
Repeat the catalog checks for all shipped runtime profiles and the documented Red Hat example. Record the tested
runner and results in `docs/modules/ROOT/pages/mcp.adoc` and update the unreleased entry in `CHANGELOG.md`.
Generated integration pins are independent.

Build the full reactor and run `python3 tools/verify_bundle_licenses.py`. Inspect the candidate
JARs against the runtime dependencies and license records in each bundle's
`src/main/legal/dependencies.tsv`. The plugin and Ship Resolver ship their generated
license and notice under `META-INF/`. The Knowledge runner ships `LICENSE.txt` and
`NOTICE.txt` at its root. The contributor guide describes how to update the inputs
to `tools/BundleLicenses.java` when a dependency or bundled model changes. Plain Apache-2.0
records check the resolved version's effective POM declarations. Supplemental terms require
the exact version reviewed.

For a Knowledge release, include the Windows native libraries and their linkage in the
Camel PMC's review of the release candidate. DJL Tokenizers loads `libwinpthread-1.dll`,
`libgcc_s_seh-1.dll` and `libstdc++-6.dll` alongside `tokenizers.dll`. The C++ runtime
imports both other DLLs, and the GCC runtime imports winpthreads. The PE import table
of `tokenizers.dll` lists the Microsoft runtime. DJL explicitly loads the MinGW DLLs.
The runner reproduces
the GCC Runtime Library Exception, GPLv3 and MinGW-w64 runtime notices. Record the
PMC's determination about the combination in the release vote. If the ASF product
modules and the GCC runtime are not combined, the PMC should seek further guidance
from ASF Legal Affairs before distribution.
[ASF GCC Runtime Library Exception policy](https://www.apache.org/legal/resolved.html#gcc-exception)
and [DJL's Windows loader](https://github.com/deepjavalibrary/djl/blob/v0.40.0/extensions/tokenizers/src/main/java/ai/djl/huggingface/tokenizers/jni/LibUtils.java).

For Kit, install the candidate and run `python3 tools/verify_installed_plugin.py`. This resolves the published
POM shape in an independent Maven project and checks the duplicate-pack diagnostic. Repeat the packaged migration
and MCP checks with the candidate GAV on both Camel hosts when a module version changes:

```bash
python3 tools/verify_camel_launcher.py --jbang-host /path/to/jbang-backed/camel \
  --plugin "org.apache.camel:camel-jbang-plugin-kit:$KIT_VERSION" --work-dir "$TMPDIR/kit-jbang" \
  --maven-repository "$HOME/.m2/repository"
# In a shell with a full JDK and no jbang on PATH:
python3 tools/verify_camel_launcher.py --launcher /path/to/Camel/bin/camel.sh \
  --plugin "org.apache.camel:camel-jbang-plugin-kit:$KIT_VERSION" --work-dir "$TMPDIR/kit-launcher" \
  --maven-repository "$HOME/.m2/repository"
```

Set `KIT_VERSION` to the candidate version and choose two new working directories under a writable `TMPDIR`.
The launcher primes the selected Knowledge runner online. To use local data, pass `--knowledge-index` with
a v1 directory for the released 0.0.2 runner. Lucene 10 runners accept v1 and v2.

1. Start from reviewed source on a release branch. Change only the selected product
   POM version and its child parent versions (or only the root version for a parent
   release). Set its SCM tag to the final tag in the table. Keep the other product's version unchanged.
2. For a product release, set its shared parent to the intended released version.
   Confirm that this parent resolves from the public repository with an empty local
   Maven repository. Do not rely on a locally installed snapshot parent.
3. For Kit, choose the tested Knowledge runner explicitly using
   `knowledge.mcp.group-id` and `knowledge.mcp.version` in `distribution.properties`.
   Version 0.0.2 remains under `io.github.luigidemasi`; migrated Knowledge builds use
   `org.apache.camel`. Verify the exact runner before changing these pins.
   Synchronize distribution mirrors with `python3 tools/sync_distribution_mirrors.py`
   and launcher fallback versions with
   `./mvnw -B -f kit/pom.xml -N antrun:run@sync-jbang-launcher-versions`.
4. Update the product README/changelog and shared Antora docs. Run
   `./mvnw -B -Psourcecheck validate`, then
   `./mvnw -B -Plinux-ship-certification -Deval.requireVectors=true clean install`
   on Linux. The Knowledge quality gate must have a working vector leg.
5. Sign the release commit. Choose the next candidate number starting at 1. Append
   `-rcN` to the final tag. The Maven version and POM SCM tag stay final so the
   approved candidate can be published without rebuilding. Sign the annotated RC
   tag with an OpenPGP key in [Camel KEYS](https://downloads.apache.org/camel/KEYS).
   For example, from the reviewed Kit release commit:

   ```bash
   target=kit
   final=camel-kit-0.4.2
   rc="$final-rc1"
   sha=$(git rev-parse HEAD)
   python3 tools/release_target.py "$target" --tag "$rc" --check-published-parent
   git verify-commit "$sha"
   git -c gpg.format=openpgp tag -s -u "$FINGERPRINT" -m "$rc" "$rc" "$sha"
   git verify-tag "$rc"
   git push origin "refs/tags/$rc"
   ```

## Stage the candidate

Check the top-level LICENSE and NOTICE against the files in the selected source
archive, including the vendored graph visualization libraries for Kit and the model,
tokenizer and test data for Knowledge. Correct any missing licensing material in the
release commit before calling the vote.

Configure Maven staging with a Central token for the project's namespace
(`MVN_CENTRAL_USER` and `MVN_CENTRAL_PASSWORD`) and the existing Maven signing
secrets (`GPG_KEY`, base64-encoded, and `GPG_ID`). The source archive is signed
on the release manager's workstation.

Dispatch **Stage Maven Release** from `main` with the target, RC tag and reviewed
40-character commit SHA. The workflow verifies the tag against Camel KEYS, archives
the shared build files and selected target from that commit, and builds the Maven
artifacts from the unpacked source. Central stops at `VALIDATED`. Record the
deployment ID from the build log and the successful Actions run and attempt.
Download its artifact named `<rc>-run-<attempt>`. It contains the source tarball and
the exact `central-bundle.zip` supplied to Central. Voters can inspect the bundle
using the Actions run link.

On the release manager's workstation, set `candidate` to the absolute directory
containing the two downloaded files. From the checked-out, verified RC, compare the
source tar streams before signing the downloaded archive. Use the release manager's
full OpenPGP fingerprint from Camel KEYS.

```bash
set -euo pipefail
archive="apache-$final-src.tar.gz"
tools/release_source.sh "$target" "$rc" | gzip -dc > "$candidate/from-tag.tar"
gzip -dc "$candidate/$archive" | cmp "$candidate/from-tag.tar" -
cd "$candidate"
gpg --armor --local-user "$FINGERPRINT" --detach-sign "$archive"
sha512sum "$archive" > "$archive.sha512"
sha512sum central-bundle.zip
```

Use the ASF distribution Subversion repository. For the first release, create
`dev/camel/camel-kit` and `release/camel/camel-kit` under
`https://dist.apache.org/repos/dist` with `svn mkdir` if absent. Stage the three
source files together in a fresh RC directory and record the printed SVN revision.

```bash
dist=https://dist.apache.org/repos/dist
dev="$dist/dev/camel/camel-kit/$rc"
svnmucc -m "Stage $rc" mkdir "$dev" \
  put "$archive" "$dev/$archive" put "$archive.asc" "$dev/$archive.asc" \
  put "$archive.sha512" "$dev/$archive.sha512"
```

## Vote on dev@camel.apache.org

Start a `[VOTE] Release Apache Camel Kit <target> <version> (RC N)` thread.
Identify the target and version, signed tag and full Git SHA, source URL and
SVN revision, source SHA-512, signing key fingerprint and Camel KEYS URL.
Include the Actions artifact link, Maven bundle SHA-512, Central deployment ID
and the vote deadline (normally at least 72 hours). Invite binding and
nonbinding votes. For Knowledge include the licensing review described above.

Before casting a binding +1, each PMC voter downloads the three source files at
the stated revision, checks the digest against the vote email, verifies the
signature and fingerprint against Camel KEYS, inspects LICENSE, NOTICE and
bundled material, and builds and tests the source on their own machine.
Set `dev`, `revision`, `archive` and `final` from the vote email. Export the exact
revision into a new directory:

```bash
svn export -r "$revision" "$dev@$revision" verify-rc
cd verify-rc
curl -fsSLo KEYS https://downloads.apache.org/camel/KEYS
gpg --import KEYS
sha512sum -c "$archive.sha512"
gpg --verify "$archive.asc" "$archive"
tar -xzf "$archive"
cd "apache-$final-src"
# Run the line for the target under vote with JDK 21:
./mvnw -B -N clean verify                                         # parent
./mvnw -B -f kit/pom.xml -Plinux-ship-certification clean verify   # Kit, on Linux
./mvnw -B -f knowledge/pom.xml -Deval.requireVectors=true clean verify  # Knowledge
```

Compare the bundle digest with the vote email, inspect its Maven coordinates and
verify the artifact signatures. The release manager posts a `[RESULT][VOTE]`
on the same list with the tally, distinguishing Camel PMC votes. Approval requires
at least three binding +1 votes and more binding +1 than binding -1 votes.
See the [ASF release policy](https://www.apache.org/legal/release-policy.html#release-approval)
and the [Camel release guide](https://camel.apache.org/manual/release-guide.html).

## Promote the approved candidate

After the passing result, use the SVN revision, Git SHA and Central deployment ID
recorded in the vote. Copy the voted source, signature and checksum in one
server-side operation. The destination is a new directory named after the final tag.

```bash
svnmucc -m "Release $final (approved $rc)" cp "$revision" "$dev" "$dist/release/camel/camel-kit/$final"
```

Confirm the files and checksum on [Apache Downloads](https://downloads.apache.org/camel/).
In [Central Portal](https://central.sonatype.com/publishing/deployments), select the voted
deployment ID, choose **Publish**, and verify that it reaches `PUBLISHED`. From the Git
checkout, create and push the signed final tag at the approved SHA. If promotion is
interrupted, inspect the destination, deployment ID and tag and resume the missing steps
with the same artifacts.

```bash
git -c gpg.format=openpgp tag -s -u "$FINGERPRINT" -m "$final" "$final" "$sha"
git push origin "refs/tags/$final"
```

Verify clean-cache installation from the public repository. Update the download page,
publish any GitHub release against the final tag and announce the release on the Camel
lists. Advance only the released target to its next snapshot, restore its SCM tag to
`HEAD`, and synchronize Kit's launcher versions when releasing Kit.

If the vote fails or the candidate changes, announce the outcome, drop its Central
deployment and remove the abandoned directory from `dist/dev`. Preserve the old tag.
Prepare a new signed RC with the next number, stage it and start a fresh vote. A
rerun that produces a different bundle also requires a fresh candidate and vote.

Before the nightly and manual Kit snapshot deployments, `python3 tools/check_camel_mcp_runner.py` resolves the
pinned runner with an empty Maven repository. When the pin is a snapshot and its release JAR appears on Maven
Central, the check stops deployment and identifies the version to verify and select.

The nightly snapshot workflow builds the root reactor. Manual snapshot dispatch can
select just the parent, Kit, or Knowledge. Independent product builds require their
chosen shared parent to be available locally or in the configured Maven repository.

## Publish index data

Index production is maintainer-triggered and independent of server releases.

1. On a branch, run
   `./mvnw -B -pl knowledge/index -am -Prebuild-index install`.
   This updates the committed index and manifest skeleton; a normal build never
   regenerates the corpus.
2. Inspect the generated changes, run
   `./mvnw -B -pl knowledge/mcp -am -Deval.requireVectors=true -Deval.requireIndexMajor=10 test`, and submit the
   signed index update for review.
3. After merge, dispatch **Index Release** from `main` with the reviewed full SHA.
   It packages the unchanged, tested index with a SHA-256 manifest under a unique
   `knowledge-index-v2-...` tag. It does not mark data as the repository's latest
   product release and does not overwrite previous assets.

The first v2 release requires a reviewed rebuild with the Lucene 10 indexer. The release
gate checks the on-disk Lucene major as well as manifest `formatVersion: 2`. Release
the compatible Knowledge server before publishing the first v2 index. Keep v1 tags
and assets available for Lucene 9 clients. Both channels use
`granite-embedding-small-english-r2-q8` with 384 dimensions. See the
[Knowledge README](../knowledge/README.md#index-distribution) for discovery, pinning,
cache fallback and legacy manifest overrides.

## Migration and Git history

Knowledge was imported as a subtree merge without rewriting its original commits.
The subsequent layout and namespace changes are separate from that import. Preserve
the merge ancestry when landing this migration: squash merging or rebasing the
import would discard the original commit identities. Historical Knowledge tags
retain their original names and targets; transfer them only after checking for
collisions. Existing release assets remain at their original repository URLs.

The migration changes Java packages to `org.apache.camel.kit` and Knowledge Maven
coordinates to `org.apache.camel`. Java consumers must update imports and Maven
dependencies; MCP clients continue to use the same protocol and tool names. Keep
legacy artifacts and download locations available for existing installations. New
index discovery becomes usable once the first compatible index release is published
in `apache/camel-kit`; until then, use an explicit legacy manifest URL or local index.
