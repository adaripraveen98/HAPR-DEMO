#!/usr/bin/env bash
# Validate REPLACE_METHOD text-splice preserves imports on Cli-8 HelpFormatter.
# Run on the cloud host after jar + docker image are ready.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="${ROOT}/hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar"
WORK="${ROOT}/d4j-splice-validate"
OLLAMA="${OLLAMA:-http://127.0.0.1:11434}"

rm -rf "$WORK"
mkdir -p "$WORK"

# Checkout Cli-8 once via a tiny classical run (or docker)
if [[ ! -d "$WORK/Cli-8b" ]]; then
  docker run --rm -v "$WORK:/workspace" -w /workspace hapr-defects4j:latest \
    defects4j checkout -p Cli -v 8b -w /workspace/Cli-8b
fi

ORIG="$WORK/Cli-8b/src/java/org/apache/commons/cli/HelpFormatter.java"
python3 - <<'PY' "$ORIG" "$WORK"
import shutil, sys
from pathlib import Path
orig = Path(sys.argv[1])
work = Path(sys.argv[2])
src = orig.read_text(encoding='utf-8')

def splice(label, needle_sig_start, replacement):
    # Find method by unique signature fragment then brace-match
    idx = src.find(needle_sig_start)
    if idx < 0:
        raise SystemExit(f'missing {needle_sig_start}')
    # walk back to start of line / modifiers
    start = src.rfind('\n', 0, idx) + 1
    # find opening brace of method
    brace = src.find('{', idx)
    bal = 0
    end = None
    for i in range(brace, len(src)):
        c = src[i]
        if c == '{': bal += 1
        elif c == '}':
            bal -= 1
            if bal == 0:
                end = i
                break
    if end is None:
        raise SystemExit('no end')
    out = src[:start] + replacement.rstrip() + src[end+1:]
    d = work / label
    d.mkdir(parents=True, exist_ok=True)
    # copy tree lightly: only HelpFormatter into a mini compile dir is hard; copy whole checkout
    dst_root = d / 'proj'
    if dst_root.exists():
        shutil.rmtree(dst_root)
    shutil.copytree(work / 'Cli-8b', dst_root, ignore=shutil.ignore_patterns('target', '.git'))
    target = dst_root / 'src/java/org/apache/commons/cli/HelpFormatter.java'
    target.write_text(out, encoding='utf-8')
    # sanity checks
    text = target.read_text(encoding='utf-8')
    assert 'import java.io.PrintWriter' in text, label
    assert 'import java.util.ArrayList' in text, label
    assert 'Licensed to the Apache Software Foundation' in text or 'Apache' in text[:500], label
    print(f'OK_PRECHECK {label} lines={text.count(chr(10))+1} imports={text.count(chr(10)+"import ")}')

# #85-style: trivial getter (should compile)
splice('attempt85_getDescPadding',
       'public int getDescPadding()',
       '''    public int getDescPadding()
    {
        return this.defaultDescPad;
    }''')

# #7-style: wrong arity (should CONTENT-fail, not import-fail)
splice('attempt7_printWrapped',
       'public void printWrapped(PrintWriter pw, int width, int nextLineTabStop, String text)',
       '''    public void printWrapped(PrintWriter pw, int width, int nextLineTabStop, String text)
    {
        StringBuffer sb = new StringBuffer(text.length());
        renderWrappedText(sb, width, nextLineTabStop, 0, text);
        printWrapped(pw, width, sb.toString());
    }''')

# #4-style: simplified findWrapPos (likely compiles with imports preserved)
splice('attempt4_findWrapPos',
       'protected int findWrapPos(String text, int width, int startPos)',
       '''    protected int findWrapPos(String text, int width, int startPos)
    {
        int pos = startPos;
        for (; pos < text.length() && pos - startPos <= width; pos++) {
            if (text.charAt(pos) == \' \' ) {
                return pos;
            }
        }
        return -1;
    }''')
print('SPLICES_READY')
PY

compile_one() {
  local label="$1"
  local dir="$WORK/$label/proj"
  echo "===== COMPILE $label ====="
  set +e
  docker run --rm -v "$dir:/workspace" -w /workspace hapr-defects4j:latest \
    defects4j compile >"$WORK/$label/compile.log" 2>&1
  local ec=$?
  set -e
  echo "exit=$ec"
  # show import presence + error summary
  local hf="$dir/src/java/org/apache/commons/cli/HelpFormatter.java"
  echo "imports_printwriter=$(grep -c 'import java.io.PrintWriter' "$hf" || true)"
  echo "imports_arraylist=$(grep -c 'import java.util.ArrayList' "$hf" || true)"
  echo "lines=$(wc -l < "$hf")"
  grep -E 'error:|cannot find symbol|cannot be applied' "$WORK/$label/compile.log" | head -20 || true
  if [[ "$ec" -eq 0 ]]; then
    echo "RESULT $label COMPILE_OK"
  else
    if grep -q 'cannot be applied to given types' "$WORK/$label/compile.log"; then
      echo "RESULT $label CONTENT_FAIL_EXPECTED_OR_SIMILAR"
    elif grep -q 'cannot find symbol' "$WORK/$label/compile.log" && ! grep -q 'import java.io.PrintWriter' "$hf"; then
      echo "RESULT $label SPLICE_FAIL_IMPORTS_STILL_MISSING"
    else
      echo "RESULT $label COMPILE_FAIL_OTHER"
    fi
  fi
}

compile_one attempt85_getDescPadding
compile_one attempt7_printWrapped
compile_one attempt4_findWrapPos
