# Independent Camel Kit releases

The repository contains three Maven release targets and a separate index-data release.
Start in the repository root. The release builds use the Maven wrapper.

| Target | POM | Final tag | Scope |
|---|---|---|---|
| Shared parent | `pom.xml` | `camel-kit-parent-X.Y.Z` | Parent POM only (`-N`) |
| Kit | `kit/pom.xml` | `camel-kit-X.Y.Z` | Kit and its modules |
| Knowledge | `knowledge/pom.xml` | `camel-kit-knowledge-X.Y.Z` | Knowledge Maven artifacts; index data ships separately |
| Index | `knowledge/index/src/main/resources/` | `knowledge-index-v2-YYYY.MM.DD-HHMMSS` | Validated ZIP and manifest |

Versions and release schedules are independent. A product release must reference an
already published, released `org.apache.camel:camel-kit-parent` version. A parent
release does not change either product version. A Knowledge release does not update
Kit's server pin automatically.

## Prepare a Maven release

Use Linux and a full JDK 21 for the release build and voter rebuild. The snapshot workflow also uses JDK 21.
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
   Set `FINGERPRINT` to the full primary-key fingerprint in uppercase hexadecimal
   without spaces. In `gpg --with-colons --list-secret-keys`, take field 10 of
   the `fpr` record immediately after your `sec` record and check it against
   Camel KEYS. For example, from the reviewed Kit release commit:

   ```bash
   export FINGERPRINT="${FINGERPRINT:?set the full Camel signing key fingerprint}"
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

Dispatch **Verify Maven Release Candidate** from `main` with the target, signed RC
tag and reviewed 40-character commit SHA. CI checks the tag against Camel KEYS and
rehearses the build from the extracted archive without signing or publishing.
Wait for that run to succeed before staging.
ASF automated signing requires an Infra-provisioned CI key and bit-for-bit
reproduction on trusted hardware. This workflow needs only read access to Git.

The release manager builds and signs both the source and Maven artifacts on trusted
hardware under their control. Use a personal OpenPGP key whose private material
has stayed under the release manager's control. Run staging interactively so
the local GnuPG agent can prompt for a passphrase or hardware token.
Configure the `apache.releases.https` server in `~/.m2/settings.xml` with your Apache
committer ID and encrypted LDAP password. With the Maven 3 wrapper, set up a master
password once using `./mvnw --encrypt-master-password` and store the result in
`~/.m2/settings-security.xml` as described in the [Maven password encryption guide](https://maven.apache.org/guides/mini/guide-encryption.html).
Run `./mvnw --encrypt-password` and paste its output into the server's `<password>` element.
Both commands prompt for the password. Restrict both files to your account (`chmod 600`).

The release profile deploys to
the ASF Nexus staging repository for `org.apache.camel`. See the
[ASF Maven publishing instructions](https://infra.apache.org/publishing-maven-artifacts.html),
[Camel release guide](https://camel.apache.org/manual/release-guide.html) and
[ASF signing guidance](https://infra.apache.org/release-signing.html#automated-release-signing).

In a clean checkout of the signed RC on that machine, set `target`, `rc`, `final`,
`sha` and `FINGERPRINT` to the reviewed values. Verify the signed tag in a separate
keyring containing Camel KEYS and check the signer's fingerprint before building.

```bash
set -euo pipefail
candidate=$(mktemp -d)
ref="refs/tags/$rc"
[[ $(git rev-parse HEAD) == "$sha" && $(git rev-parse "$ref^{commit}") == "$sha" ]]
[[ $(git for-each-ref --format='%(tag)' "$ref") == "$rc" ]]
(
  export GNUPGHOME="$candidate/keys"
  install -d -m 700 "$GNUPGHOME"
  curl -fsSL https://downloads.apache.org/camel/KEYS | gpg --batch --import
  git verify-tag --raw "$ref" 2> "$candidate/tag.status"
  awk -v key="$FINGERPRINT" '$2 == "VALIDSIG" && $NF == key { found = 1 } END { exit !found }' "$candidate/tag.status"
)
python3 tools/release_target.py "$target" --tag "$rc" --check-published-parent
archive="apache-$final-src.tar.gz"
tools/release_source.sh "$target" "$rc" > "$candidate/$archive"
cd "$candidate"
gpg --armor --local-user "$FINGERPRINT" --detach-sign "$archive"
sha512sum "$archive" > "$archive.sha512"
tar -xzf "$archive"
(cd "apache-$final-src" && FINGERPRINT="$FINGERPRINT" tools/build_release.sh "$target" "$rc" stage)
```

In [Apache Nexus](https://repository.apache.org/#stagingRepositories), select the
staging repository created by this build, check that it contains only this candidate,
and **Close** it. Wait for the close checks to pass. Record its repository ID and
closed content URL for voters. If staging fails, drop the partial repository before
retrying. The **Release** action requires a passing vote.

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
Include the closed Nexus repository ID and content URL, Linux and JDK versions
used to build it, the CI rehearsal link and the vote deadline (normally at least
72 hours). Invite binding and nonbinding votes.

For Knowledge, give the actual compressed size (`wc -c < "$archive"`) and flag
the model and index licensing material for review. The current archive is about
93 MiB compressed. It includes the committed ONNX model weights and tokenizers
used by the offline runner, and Lucene segments used by the vector retrieval tests.
The index ZIP has its own release schedule and is excluded from Maven staging.
Include the Windows native-library licensing review described above.

Before casting a binding +1, rebuild from the voted revision on your own trusted
Linux machine with the release JDK. Set `dev`, `revision`, `archive`, `final`,
`target`, `rc`, `FINGERPRINT` and `staging` (the closed repository content URL)
from the vote. Use GnuPG 2.4.1 or later for the signer check. Compare the source
SHA-512 with the vote email, confirm the signing fingerprint against Camel KEYS,
and inspect LICENSE, NOTICE and the bundled files. The rebuild runs the target's
tests, attaches its release artifacts and writes them to a new local Maven repository.

```bash
set -euo pipefail
svn export -r "$revision" "$dev@$revision" verify-rc
cd verify-rc
export GNUPGHOME="$PWD/keys"
install -d -m 700 "$GNUPGHOME"
curl -fsSL https://downloads.apache.org/camel/KEYS | gpg --batch --import
sha512sum -c "$archive.sha512"
gpg --assert-signer "$FINGERPRINT" --verify "$archive.asc" "$archive"
tar -xzf "$archive"
cd "apache-$final-src"
rebuilt=$(mktemp -d)
tools/build_release.sh "$target" "$rc" rebuild "$rebuilt"
```

Compare the closed Nexus file listing with the rebuilt coordinates and classifiers.
Check every staged POM and JAR, including sources, Javadocs and the Knowledge
runner. Inspect `META-INF/LICENSE` and `META-INF/NOTICE` in the sources and
Javadoc JARs. Verify each signature against the voted key and compare the artifact
with your rebuild:

```bash
download=$(mktemp -d)
cd "$rebuilt"
shopt -s nullglob
files=(org/apache/camel/*/*/*.pom org/apache/camel/*/*/*.jar)
(( ${#files[@]} > 0 ))
for file in "${files[@]}"; do
  mkdir -p "$download/$(dirname "$file")"
  curl -fsSLo "$download/$file" "${staging%/}/$file"
  curl -fsSLo "$download/$file.asc" "${staging%/}/$file.asc"
  gpg --assert-signer "$FINGERPRINT" --verify "$download/$file.asc" "$download/$file"
  if ! cmp "$file" "$download/$file"; then
    printf '%s\n' "$file" >> "$download/differences"
  fi
done
```

Investigate every entry in `$download/differences` with
`diffoscope "$rebuilt/$file" "$download/$file"`. The Knowledge runner uses
Quarkus build-time bytecode generation. Two builds can assign different
`proxykey` numbers to the same recorder operations, or register configuration
mappings and MCP converters in a different order. Use `javap -p -c -classpath <jar> <class>`
on each copy to inspect the operations that write and read each key. Check that
the application classes, models and dependencies match. Report what differed and why on the
vote thread. Withhold a binding +1 for any unexplained difference, missing or
extra artifact, or invalid signature.

The release manager posts a `[RESULT][VOTE]`
on the same list with the tally, distinguishing Camel PMC votes. Approval requires
at least three binding +1 votes and more binding +1 than binding -1 votes.
See the [ASF release policy](https://www.apache.org/legal/release-policy.html#release-approval)
and the [Camel release guide](https://camel.apache.org/manual/release-guide.html).

## Promote the approved candidate

After the passing result, use the SVN revision, Git SHA and closed Nexus repository ID
recorded in the vote. Copy the voted source, signature and checksum in one
server-side operation. The destination is a new directory named after the final tag.

```bash
svnmucc -m "Release $final (approved $rc)" cp "$revision" "$dev" "$dist/release/camel/camel-kit/$final"
```

Confirm the files and checksum on [Apache Downloads](https://downloads.apache.org/camel/).
In Apache Nexus, select the voted repository ID, choose **Release**, and verify that
its artifacts sync to Maven Central. From the Git checkout, create and push the
signed final tag at the approved SHA. If promotion is interrupted, inspect the
destination, Nexus repository and tag and resume with the same artifacts.

```bash
git -c gpg.format=openpgp tag -s -u "$FINGERPRINT" -m "$final" "$final" "$sha"
git push origin "refs/tags/$final"
```

Verify clean-cache installation from Maven Central. Update the download page,
publish any GitHub release against the final tag and announce the release on the Camel
lists. After confirming the promoted files on Apache Downloads, remove the approved RC
from `dist/dev` at its voted revision:

```bash
svnmucc -r "$revision" -m "Remove promoted $rc" rm "$dev"
```

Keep the latest release of each active branch for each target in `dist/release`.
Set `previous` to the superseded final tag on the same branch. Verify its archive, signature
and checksum are available under
`https://archive.apache.org/dist/camel/camel-kit/<previous-final-tag>/`, then
remove that specific directory with
`svn delete -m "Retire $previous" "$dist/release/camel/camel-kit/$previous"`.
Other targets and active branches have independent versions. See the [ASF distribution policy](https://infra.apache.org/release-distribution.html#archival).

Advance only the released target to its next snapshot, restore its SCM tag to
`HEAD`, and synchronize Kit's launcher versions when releasing Kit.

If the vote fails or the candidate changes, announce the outcome, **Drop** its Nexus
staging repository and remove the abandoned directory from `dist/dev`. Preserve the
old tag. Prepare a new signed RC with the next number, stage it and start a fresh vote.

## Publish Maven snapshots

Before the nightly and manual Kit snapshot deployments, `python3 tools/check_camel_mcp_runner.py` resolves the
pinned runner with an empty Maven repository. When the pin is a snapshot and its release JAR appears on Maven
Central, the check stops deployment and identifies the version to verify and select.

The nightly workflow publishes the root reactor to the ASF Nexus snapshot repository.
Manual dispatch can select just the parent, Kit, or Knowledge. The deploy step uses the
ASF snapshot deployer secrets `NEXUS_USER` and `NEXUS_PW` for Maven server
`apache.snapshots.https`. The repository must have access to both secrets before deployment.
For a workstation deployment, configure the same server ID with your encrypted Apache
committer password as described under “Stage the candidate”. Independent product builds
require their chosen shared parent to be available locally or in a configured Maven
repository. Consumers resolve the deployed versions from [Apache snapshots](https://repository.apache.org/snapshots/).
Kit also retains the Sonatype snapshot repository for older `io.github.luigidemasi` Knowledge runners.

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
