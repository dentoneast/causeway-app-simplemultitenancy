#!/usr/bin/env bash
# Session fixation: send a chosen JSESSIONID before login, see whether login issues a different one (test fixture).
PORT=${1:-38082}; B=http://127.0.0.1:$PORT; FIX=fixedattackerid0123456789ABCDEF
H=$(mktemp); J=$(mktemp)
echo "Cookie: JSESSIONID=$FIX" > /dev/null
curl -s -o pre-fix.html -H "Cookie: JSESSIONID=$FIX" "$B/wicket/signin"
ACT=$(grep -o '<form[^>]*signInForm[^>]*>' pre-fix.html | head -1 | sed -E 's/.*action="([^"]*)".*/\1/' | sed 's/&amp;/\&/g')
curl -s -D "$H" -o /dev/null -H "Cookie: JSESSIONID=$FIX" -X POST \
  --data-urlencode "username=sven" --data-urlencode "password=$(cat /tmp/b4/throwaway-login.pw)" \
  --data-urlencode "timezone=599" --data-urlencode "rememberMeContainer:rememberMe=on" "$B/wicket/${ACT#./}"
echo "login: $(grep -m1 '^HTTP' $H | tr -d '\r')"
NEW=$(grep -i '^set-cookie: JSESSIONID' $H | sed -E 's/.*JSESSIONID=([^;]*).*/\1/' | tr -d '\r')
echo "fixed id sent: $FIX"
echo "id issued at login: ${NEW:-none}"
if [ -z "$NEW" ]; then echo "regenerated: no id issued (cannot confirm)"; elif [ "$NEW" != "$FIX" ]; then echo "regenerated: yes"; else echo "regenerated: NO (fixation possible)"; fi
rm -f "$H" "$J"
