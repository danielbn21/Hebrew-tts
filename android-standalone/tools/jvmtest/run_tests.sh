#!/usr/bin/env bash
# Compares the Kotlin Hebrew phonemizer with the Python original on ~2500 generated inputs.
#   pip install phonikud num2words regex          (Python 3.12)
#   a Kotlin compiler (kotlinc) and a JDK on PATH
set -euo pipefail
cd "$(dirname "$0")"
kotlinc ../../app/src/main/java/com/example/hebrewttslocal/core/*.kt Main.kt -include-runtime -d /tmp/core-test.jar
python gen_cases.py                       # writes cases.txt + expected.txt (Python reference)
java -jar /tmp/core-test.jar cases.txt actual.txt
python - <<'PY'
cases = open('cases.txt', encoding='utf8').read().split('\n')
exp = open('expected.txt', encoding='utf8').read().split('\n')
act = open('actual.txt', encoding='utf8').read().split('\n')
bad = [(c, e, a) for c, e, a in zip(cases, exp, act) if not e.startswith('!!EXC') and e != a]
for c, e, a in bad[:10]: print('INPUT', repr(c), '\n  python', e, '\n  kotlin', a)
print('mismatches:', len(bad), 'of', len(cases))
raise SystemExit(1 if bad else 0)
PY
