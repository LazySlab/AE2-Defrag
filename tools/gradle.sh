#!/usr/bin/env bash
# Offline Gradle with the tools and mod jars this machine already has. Reads the mods folder, never writes to it.
#   tools/gradle.sh build                                       the jar for players, in build/libs
#   tools/gradle.sh -PgameTests runGameTestServer               the tests, with ExtendedAE and MEGA Cells
#   tools/gradle.sh -PgameTests -Pminimal runGameTestServer     the tests, with AE2 alone
#   tools/gradle.sh -PgameTests -Pexpanded runGameTestServer    the tests, with Expanded AE as well
#   tools/gradle.sh -PgameTests -Pthings=<jar> runGameTestServer    the tests, with AE2 Things as well (several jars with a comma in between)
# Passed means the log says "All N required tests passed". Gradle may well exit with 0 when the server never came up.
# MODS_DIR: another folder of mod jars. NEOFORGE: another version, such as 21.1.265.
set -euo pipefail
cd "$(dirname "$0")/.."
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.cache/gradle}"
if [[ -z ${GRADLE_BIN:-} ]]; then
    shopt -s nullglob
    cached=("$GRADLE_USER_HOME"/wrapper/dists/gradle-9.2.1-bin/*/gradle-9.2.1/bin/gradle)
    GRADLE_BIN=${cached[0]:-gradle}
fi
mods=${MODS_DIR:-$PWD/local-mods}
if ! compgen -G "$mods/appliedenergistics2-*.jar" > /dev/null; then
    printf '%s\n' 'Set MODS_DIR to a folder with the AE2, GuideME, ExtendedAE, Glodium and MEGA Cells jars.' >&2
    exit 2
fi
exec "$GRADLE_BIN" --offline --console=plain --max-workers=5 "-PmodsDir=$mods" ${NEOFORGE:+"-PneoVersion=$NEOFORGE"} "$@"
