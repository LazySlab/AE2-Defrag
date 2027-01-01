#!/usr/bin/env bash
# tools/gradle.sh checkAll    JUnit, release jar and Horizon-QA on a dedicated server
# tools/gradle.sh build       just JUnit and the release jar
set -euo pipefail
cd "$(dirname "$0")/.."
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$HOME/.cache/gradle}
export VERSION=${VERSION:-1.3.1}
shopt -s nullglob
jdk=("$GRADLE_USER_HOME"/jdks/eclipse_adoptium-25-*/bin/java)
if (( ${#jdk[@]} )); then export JAVA_HOME=${jdk[0]%/bin/java}; fi
cached=("$GRADLE_USER_HOME"/wrapper/dists/gradle-9.7.1-bin/*/gradle-9.7.1/bin/gradle)
gradle=("${GRADLE_BIN:-${cached[0]:-gradle}}" --console=plain --max-workers=5)
if [[ -z ${ONLINE:-} ]]; then gradle+=(--offline); fi
if [[ ${1:-} != checkAll ]]; then exec "${gradle[@]}" "$@"; fi

"${gradle[@]}" build
mkdir -p run/server build/horizonqa
report=$(mktemp -d "$PWD/build/horizonqa/run.XXXXXXXX")
# RFG otherwise prompts for the server's first-run settings. HQA skips network binding in CI.
if [[ ! -f run/server/eula.txt ]]; then printf 'eula=true\n' > run/server/eula.txt; fi
if [[ ! -f run/server/server.properties ]]; then
    printf 'server-ip=127.0.0.1\nserver-port=25796\nonline-mode=false\nlevel-name=horizonqa\n' > run/server/server.properties
fi
"${gradle[@]}" -PgameTests runServer --mcJvmArgs=-Djava.awt.headless=true \
    --mcJvmArgs=-Dhorizonqa.mode=ci --mcJvmArgs=-Dhorizonqa.turbo=8 --mcJvmArgs=-Dhorizonqa.tests=ae2defrag \
    --mcJvmArgs="-Dhorizonqa.reportDir=$report" || failed=$?
python3 -I - "$report" "build/libs/ae2defrag-1.7.10-$VERSION.jar" <<'PY'
import json, pathlib, re, sys, xml.etree.ElementTree as xml, zipfile

with zipfile.ZipFile(sys.argv[2]) as jar:
    for name in jar.namelist():
        if re.search(r'META-INF/versions/|horizonqa|(?:Tests|Fixtures)(?:\$.*)?\.class$', name):
            sys.exit(f'Unexpected release entry: {name}')
        if name.endswith('.class') and int.from_bytes(jar.read(name)[6:8], 'big') > 52:
            sys.exit(f'Not Java 8 bytecode: {name}')

units = [xml.parse(p).getroot() for p in pathlib.Path('build/test-results/test').glob('TEST-*.xml')]
total = sum(int(s.get('tests')) for s in units)
if total < 18 or any(int(s.get(k)) for s in units for k in ('skipped', 'errors', 'failures')):
    sys.exit(f'Expected at least 18 passing unit tests, found {total} tests')
result = json.loads((pathlib.Path(sys.argv[1]) / 'horizonqa-result.json').read_text())
counts = result['counts']
passed, tests = counts['passed'], counts['selectedTests']
print(f'JUnit {total}/{total}, Horizon-QA {passed}/{tests}, total {total + passed}/{total + tests}')
expected = sum(len(re.findall(r'@GameTest\b', p.read_text())) for p in pathlib.Path('src/gametest/java').rglob('*.java'))
if result['exitCode'] or not tests or passed != tests or tests != expected:
    sys.exit(f'Expected {expected} game tests, all passing. See {sys.argv[1]}')
print(f'All {total + tests} required tests passed')
PY
exit "${failed:-0}"
