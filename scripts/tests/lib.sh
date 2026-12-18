# shared helpers for the shell tests: stubbed commands on PATH, a call log, asserts
setup_stubs() {
  T=$(mktemp -d); STUBS=$T/bin; LOG=$T/calls.log; mkdir -p "$STUBS"; : >"$LOG"
  export T STUBS LOG PATH="$STUBS:$PATH"
}
# stub <name> <script body>: every call is logged to $LOG as "name args"
stub() {
  printf '#!/usr/bin/env bash\necho "%s $*" >>"$LOG"\n%s\n' "$1" "$2" >"$STUBS/$1"
  chmod +x "$STUBS/$1"
}
FAILS=0
ok()   { echo "ok   - $1"; }
fail() { echo "FAIL - $1"; FAILS=$((FAILS+1)); }
assert_contains() { grep -qF -- "$2" <<<"$1" && ok "$3" || fail "$3 (missing: $2)"; }
assert_absent()   { grep -qF -- "$2" <<<"$1" && fail "$3 (found: $2)" || ok "$3"; }
finish() { if [ "$FAILS" -eq 0 ]; then echo "all passed"; else echo "$FAILS failed"; exit 1; fi; }
