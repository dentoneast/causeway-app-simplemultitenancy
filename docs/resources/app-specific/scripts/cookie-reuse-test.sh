#!/usr/bin/env bash
# Recipe item 10: one login session cookie replayed across appspaces (test fixture; not part of the repository).
# Expects: JWKS on 8097 (mk.py jwks), throwaway DB b4-pg, app on PORT, throwaway-login.pw, /tmp/jwt-verify/acme.uuid.
# usage: cookie-reuse-test.sh PORT
set -u
PORT=${1:-38080}
B=http://127.0.0.1:$PORT
DEFAULT=00000000-0000-0000-0000-000000000001
SECOND=00000000-0000-0000-0000-000000000002
ACME=$(cat /tmp/jwt-verify/acme.uuid)
MINT=/tmp/b4/mk.py
BODY=$(mktemp); J=$(mktemp)
PASS=0; FAIL=0

check() { # name expected observed
  if [[ "$2" == "$3" ]]; then PASS=$((PASS+1)); r=PASS; else FAIL=$((FAIL+1)); r=FAIL; fi
  printf '%-4s | %-66s | %-12s | %s\n' "$r" "$1" "$2" "$3"
}
code() { curl -s -o "$BODY" -w '%{http_code}' "$@"; }
has()  { grep -q "$1" "$BODY" && echo 1 || echo 0; }

# 1. One login; the resulting session cookie is the only cookie used below.
curl -s -c "$J" -b "$J" -o /tmp/b4/cr-pre.html "$B/wicket/signin"
ACT=$(grep -o '<form[^>]*signInForm[^>]*>' /tmp/b4/cr-pre.html | head -1 | sed -E 's/.*action="([^"]*)".*/\1/' | sed 's/&amp;/\&/g')
LOGIN=$(curl -s -o /dev/null -w '%{http_code}' -c "$J" -b "$J" -X POST \
  --data-urlencode "username=sven" --data-urlencode "password=$(cat /tmp/b4/throwaway-login.pw)" \
  --data-urlencode "timezone=599" --data-urlencode "rememberMeContainer:rememberMe=on" "$B/wicket/${ACT#./}")
check "login sven once (302)" 302 "$LOGIN"
COOKIE_BEFORE=$(grep JSESSIONID "$J" | awk '{print $7}')

TSD=$(python3 $MINT token sven $DEFAULT)
TSS=$(python3 $MINT token sven $SECOND)
TACME=$(python3 $MINT token sven $ACME)

# 2. Same cookie, default appspace token: sees only default objects.
check "/custom default token + reused cookie (200)" 200 "$(code -b "$J" -H "Authorization: Bearer $TSD" "$B/custom/simpleObjects")"
check "  default-object-1 visible" 1 "$(has 'default-object-1')"
check "  second-object-1 not visible" 0 "$(has 'second-object-1')"

# 3. Same cookie, second appspace token: sees only second objects.
check "/custom second token + reused cookie (200)" 200 "$(code -b "$J" -H "Authorization: Bearer $TSS" "$B/custom/simpleObjects")"
check "  second-object-1 visible" 1 "$(has 'second-object-1')"
check "  default-object-1 not visible" 0 "$(has 'default-object-1')"

# 4. Same cookie, non-member appspace token: refused.
check "/custom non-member appspace token + reused cookie (403)" 403 "$(code -b "$J" -H "Authorization: Bearer $TACME" "$B/custom/simpleObjects")"

# 5. Same cookie, no bearer: refused (cookies are not accepted on API paths).
check "/custom reused cookie, no bearer (401)" 401 "$(code -b "$J" "$B/custom/simpleObjects")"

# 6. Alternating default/second with the same cookie: no state carried between requests.
check "default, second, default alternation (200 200 200)" "200 200 200" \
  "$(a=$(code -b "$J" -H "Authorization: Bearer $TSD" "$B/custom/simpleObjects"); b=$(code -b "$J" -H "Authorization: Bearer $TSS" "$B/custom/simpleObjects"); c=$(code -b "$J" -H "Authorization: Bearer $TSD" "$B/custom/simpleObjects"); echo "$a $b $c")"
code -b "$J" -H "Authorization: Bearer $TSD" "$B/custom/simpleObjects" >/dev/null
check "  after alternation, default still sees only default objects" 0 "$(has 'second-object-1')"

COOKIE_AFTER=$(grep JSESSIONID "$J" | awk '{print $7}')
echo "cookie id unchanged by API calls: $([ "$COOKIE_BEFORE" = "$COOKIE_AFTER" ] && echo yes || echo no)"
echo
echo "PASS=$PASS FAIL=$FAIL"
rm -f "$J" "$BODY"
