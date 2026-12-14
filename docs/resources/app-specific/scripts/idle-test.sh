#!/usr/bin/env bash
# Session ID regeneration at login and idle expiry (test fixture; not part of the repository).
set -u
PORT=${1:-38082}; WAIT=${2:-75}
B=http://127.0.0.1:$PORT
J=$(mktemp)
sid() { grep JSESSIONID "$1" | awk '{print $7}'; }
curl -s -c "$J" -b "$J" -o /tmp/b4/idle-pre.html "$B/wicket/signin"
PRE=$(sid "$J"); echo "pre-login JSESSIONID set: $([ -n "$PRE" ] && echo yes || echo no)"
ACT=$(grep -o '<form[^>]*signInForm[^>]*>' /tmp/b4/idle-pre.html | head -1 | sed -E 's/.*action="([^"]*)".*/\1/' | sed 's/&amp;/\&/g')
LOGIN=$(curl -s -o /dev/null -w '%{http_code}' -c "$J" -b "$J" -X POST \
  --data-urlencode "username=sven" --data-urlencode "password=$(cat /tmp/b4/throwaway-login.pw)" \
  --data-urlencode "timezone=599" --data-urlencode "rememberMeContainer:rememberMe=on" "$B/wicket/${ACT#./}")
POST=$(sid "$J"); echo "login status: $LOGIN"
echo "session ID changed at login: $([ "$PRE" != "$POST" ] && echo yes || echo no)"
echo "active check: $(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' -b "$J" "$B/wicket/")"
echo "sleeping ${WAIT}s"; sleep "$WAIT"
echo "after idle: $(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' -b "$J" "$B/wicket/")"
rm -f "$J"
