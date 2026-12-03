#!/usr/bin/env bash
# Write the selected Maven target's source archive to stdout from its checked-out RC tag.
set -euo pipefail

target=${1:?expected parent, kit or knowledge}
tag=${2:?expected candidate tag}
python3 tools/release_target.py "$target" --tag "$tag" >/dev/null
commit=$(git rev-parse "refs/tags/$tag^{commit}")
if [[ "$(git rev-parse HEAD)" != "$commit" ]]; then
  echo "Check out the candidate tag $tag before creating its source archive" >&2
  exit 1
fi

# Include shared build inputs and the data used by the selected product's tests.
paths=(LICENSE NOTICE README.md CONTRIBUTING.md CHANGELOG.md docs tools .github/workflows/release.sh .mvn mvnw mvnw.cmd
       pom.xml camel-kit-formatter-config.xml distribution.properties)
if [[ "$target" != parent ]]; then
  paths+=("$target")
fi
if [[ "$target" == kit ]]; then
  paths+=(jbang-catalog.json)
fi
git -c tar.umask=0002 archive --prefix="apache-${tag%-rc*}-src/" --format=tar "$commit" -- "${paths[@]}" | gzip -n
