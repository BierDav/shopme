#!/bin/sh
# Overdub has no release yet. This builds the commit that gradle/libs.versions.toml names,
# publishes it to the local Maven repository (~/.m2) and leaves the command line tool in
# build/overdub/modules/cli/build/install/overdub/bin/overdub.
set -eu
cd "$(dirname "$0")/.."
version=$(sed -n 's/^overdub = "\(.*\)"$/\1/p' gradle/libs.versions.toml)
checkout=build/overdub
[ -d "$checkout" ] || git clone --quiet https://github.com/BierDav/overdub.git "$checkout"
git -C "$checkout" fetch --quiet
git -C "$checkout" checkout --quiet --detach "${version##*-}"
"$checkout/gradlew" -p "$checkout" publishToMavenLocal :overdub-cli:installDist -Poverdub.version="$version" "$@"
