#!/usr/bin/env bash
# secman-admin session cookie + bearer tokens for sven/secman-admin per appspace (test fixture).
PORT=${1:-38080}; B=http://127.0.0.1:$PORT; J=$(mktemp)
D=00000000-0000-0000-0000-000000000001; S=00000000-0000-0000-0000-000000000002
curl -s -c $J -b $J -o pre-a.html "$B/wicket/signin"
ACT=$(grep -o '<form[^>]*signInForm[^>]*>' pre-a.html | head -1 | sed -E 's/.*action="([^"]*)".*/\1/' | sed 's/&amp;/\&/g')
L=$(curl -s -o /dev/null -w '%{http_code}' -c $J -b $J -X POST --data-urlencode "username=secman-admin" --data-urlencode "password=$(cat /tmp/b4/throwaway-login.pw)" --data-urlencode "timezone=599" --data-urlencode "rememberMeContainer:rememberMe=on" "$B/wicket/${ACT#./}")
echo "admin session login: $L (302 expected)"
TA_D=$(python3 /tmp/b4/mk.py token secman-admin $D); TA_S=$(python3 /tmp/b4/mk.py token secman-admin $S)
TS_D=$(python3 /tmp/b4/mk.py token sven $D)
for t in "admin-bearer default:$TA_D:$D" "admin-bearer second:$TA_S:$S" "sven-bearer default:$TS_D:$D"; do
  IFS=: read n tok ap <<<"$t"
  c=$(curl -s -o /tmp/b4/ac-body.txt -w '%{http_code}' -b $J -H "Authorization: Bearer $tok" "$B/custom/simpleObjects")
  g=$(curl -s -o /dev/null -w '%{http_code}' -b $J -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' -X POST -d '{"query":"{ __typename }"}' "$B/graphql")
  echo "$n | /custom $c | /graphql $g"
done
rm -f $J
