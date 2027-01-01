#!/usr/bin/env bash
# Gradle with what this machine already has.
#   tools/gradle.sh build                                       the jar for players, in build/libs
#   tools/gradle.sh -PgameTests runGameTestServer               the tests, with ExtendedAE and MEGA Cells
#   tools/gradle.sh -PgameTests -Pminimal runGameTestServer     the tests, with AE2 alone
#   tools/gradle.sh -PgameTests -Pthings=<jar>[,<jar>] runGameTestServer  also with AE2 Things
# Passed means the log says "All N required tests passed". Gradle may well exit with 0 when the server never came up.
# Other versions: -Pae2=<Modrinth version id> -PloaderVersion=0.16.14 -PapiVersion=0.92.6+1.20.1
set -euo pipefail
cd "$(dirname "$0")/.."
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.cache/gradle}"
if [[ -z ${GRADLE_BIN:-} ]]; then
    shopt -s nullglob
    cached=("$GRADLE_USER_HOME"/wrapper/dists/gradle-9.2.1-bin/*/gradle-9.2.1/bin/gradle)
    GRADLE_BIN=${cached[0]:-gradle}
fi
exec "$GRADLE_BIN" --console=plain --max-workers=5 "$@"
