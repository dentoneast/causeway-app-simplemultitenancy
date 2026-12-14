#!/usr/bin/env bash
# Bearer + session cookie checks for /custom, /graphql and /restful (test fixture; not part of the repository).
# usage: bearer-cookie-test.sh PORT
set -u
PORT=${1:-38080}
B=http://127.0.0.1:$PORT
DEFAULT=00000000-0000-0000-0000-000000000001
SECOND=00000000-0000-0000-0000-000000000002
ACME=$(cat /tmp/jwt-verify/acme.uuid)
MINT=/tmp/b4/mk.py
BODY=/tmp/b4/bc-body.txt
J=$(mktemp)
PASS=0; FAIL=0
GQL='{"query":"{ __typename }"}'

check() { # name expected observed
  if [[ "$2" == "$3" ]]; then PASS=$((PASS+1)); r=PASS; else FAIL=$((FAIL+1)); r=FAIL; fi
  printf '%-4s | %-62s | %-5s | %s\n' "$r" "$1" "$2" "$3"
}
code() { curl -s -o "$BODY" -w '%{http_code}' "$@"; }
has() { grep -q "$1" "$BODY" && echo 1 || echo 0; }

# 1. Session login as sven (302 to /wicket/ with a JSESSIONID on success)
curl -s -c "$J" -b "$J" -o /tmp/b4/bc-pre.html "$B/wicket/signin"
ACT=$(grep -o '<form[^>]*signInForm[^>]*>' /tmp/b4/bc-pre.html | head -1 | sed -E 's/.*action="([^"]*)".*/\1/' | sed 's/&amp;/\&/g')
LOGIN=$(curl -s -o /dev/null -w '%{http_code}' -c "$J" -b "$J" -X POST \
  --data-urlencode "username=sven" --data-urlencode "password=$(cat /tmp/b4/throwaway-login.pw)" \
  --data-urlencode "timezone=599" --data-urlencode "rememberMeContainer:rememberMe=on" "$B/wicket/${ACT#./}")
check "session login sven (302 expected)" 302 "$LOGIN"
SESS=$(grep -c JSESSIONID "$J")
check "session cookie present" 1 "$([ "$SESS" -ge 1 ] && echo 1 || echo 0)"
COOKIE=(-b "$J")

TSD=$(python3 $MINT token sven $DEFAULT)
TSS=$(python3 $MINT token sven $SECOND)
TA=$(python3 $MINT token alice $DEFAULT)
TACME=$(python3 $MINT token sven $ACME)

# 2. /custom with bearer + cookie
check "/custom: bearer sven(default) + cookie" 200 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TSD" "$B/custom/simpleObjects")"
check "  body has default-object-1" 1 "$(has 'default-object-1')"
check "/custom: bearer sven(second) + cookie" 200 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TSS" "$B/custom/simpleObjects")"
check "  body has no default-object-1 (isolated appspace)" 0 "$(has 'default-object-1')"
check "/custom: cookie only, no bearer" 401 "$(code "${COOKIE[@]}" "$B/custom/simpleObjects")"
check "/custom: bearer alice(no membership) + sven cookie" 403 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TA" "$B/custom/simpleObjects")"
check "/custom: bearer sven(non-member appspace) + cookie" 403 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TACME" "$B/custom/simpleObjects")"

# 3. /graphql with bearer + cookie
check "/graphql: bearer sven(default) + cookie" 200 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TSD" -H 'Content-Type: application/json' -X POST -d "$GQL" "$B/graphql")"
check "  body has data" 1 "$(has '"data"')"
check "/graphql: bearer sven(second) + cookie" 200 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TSS" -H 'Content-Type: application/json' -X POST -d "$GQL" "$B/graphql")"
check "/graphql: cookie only, no bearer" 401 "$(code "${COOKIE[@]}" -H 'Content-Type: application/json' -X POST -d "$GQL" "$B/graphql")"
check "/graphql: malformed bearer + cookie" 401 "$(code "${COOKIE[@]}" -H "Authorization: Bearer nope" -H 'Content-Type: application/json' -X POST -d "$GQL" "$B/graphql")"

# 4. /restful with bearer + cookie
check "/restful/user: bearer sven(default) + cookie" 200 "$(code "${COOKIE[@]}" -H "Authorization: Bearer $TSD" "$B/restful/user")"
check "/restful/user: cookie only, no bearer" 401 "$(code "${COOKIE[@]}" "$B/restful/user")"

echo
echo "PASS=$PASS FAIL=$FAIL"
rm -f "$J"
