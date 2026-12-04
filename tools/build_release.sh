#!/usr/bin/env bash
# Build the selected target from the unpacked candidate on Linux with JDK 21.
set -euo pipefail

target=${1:?expected parent, kit or knowledge}
tag=${2:?expected candidate tag}
arguments=$(python3 tools/release_target.py "$target" --tag "$tag")
mapfile -t target_args <<< "$arguments"
profiles=sourcecheck,release
if [[ "$target" == kit ]]; then
  profiles+=,linux-ship-certification
fi

case "${3:-}" in
  stage)
    options=("-Dgpg.keyname=${FINGERPRINT:?set your full OpenPGP fingerprint}")
    ;;
  rebuild)
    repository=$(cd "${4:?expected an empty directory for the rebuilt artifacts}" && pwd -P)
    options=(-B -Dgpg.skip=true "-DaltReleaseDeploymentRepository=rebuild::file://$repository")
    ;;
  *)
    echo "Usage: $0 TARGET RC {stage|rebuild DIRECTORY}" >&2
    exit 2
    ;;
esac
# ZIP tools encode local time and Javadoc uses the default locale.
export TZ=UTC LC_ALL=C.UTF-8
# git archive gives every source file the candidate commit timestamp.
timestamp=$(date -u -r pom.xml +%FT%TZ)
exec ./mvnw "${target_args[@]}" -P"$profiles" -Deval.requireVectors=true \
  -Dproject.build.outputTimestamp="$timestamp" -Dquarkus.package.output-timestamp="$timestamp" \
  -DdeployAtEnd=true "${options[@]}" clean deploy
