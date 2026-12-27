#!/bin/bash
# Starts the file server with made-up files and asks it for everything it should and shouldn't give.
# Needs Docker and curl. It opens no port, uses its own names, and removes what it made.
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d)
export STORE_SITE=$work/site STORE_USER="$(id -u):$(id -g)"
project=store-test-$$
network=$project-net
sed "s/goreecloud-app-store-ingress/$network/" compose.yaml > "$work/compose.yaml"
cp Caddyfile "$work/"
up() { docker compose -p "$project" -f "$work/compose.yaml" "$@"; }
trap 'up down --volumes --timeout 2 >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
mkdir "$STORE_SITE"
hash=$(printf 'app' | sha256sum | cut -c1-64)
printf 'app' > "$STORE_SITE/$hash.apk"
printf '{}' | tee "$STORE_SITE/timestamp.json" "$STORE_SITE/1.root.json" > "$STORE_SITE/$hash.catalog.json"
printf 'secret' | tee "$STORE_SITE/fresh.pem" "$STORE_SITE/.hidden" > "$work/outside.txt"
chmod 755 "$work" "$STORE_SITE"
up up -d --quiet-pull --wait
box=$(up ps -q files)
at=$(docker inspect "$box" --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}')
bad=0
ask() { # expected-status path [curl options]
	local want=$1 path=$2; shift 2
	local got; got=$(curl -s -o "$work/body" -w '%{http_code}' --path-as-is --max-time 5 "$@" "http://$at:8080$path")
	if [ "$got" = "$want" ] && ! grep -q secret "$work/body"; then echo "ok   $want $path"; else echo "BAD  $got instead of $want $path"; bad=1; fi
}
ask 200 "/v1/$hash.apk"; cmp -s "$work/body" "$STORE_SITE/$hash.apk" || { echo "BAD  the file changed on the way"; bad=1; }
ask 200 /v1/timestamp.json
ask 200 /v1/1.root.json
ask 200 "/v1/$hash.catalog.json"
ask 206 "/v1/$hash.apk" -H 'Range: bytes=0-1'
for path in / /v1 /v1/ /v1/fresh.pem /v1/.hidden /v1/0.root.json /v1/2.root.json "/v1/$hash.png" "/v1/${hash^^}.apk" "/$hash.apk" /timestamp.json \
	/v1/../../outside.txt /v1/..%2f..%2foutside.txt /v1/%2e%2e/etc/caddy/Caddyfile "/v1/$hash.apk/" "/v1/$hash.apk/x" "/v1/$hash.apk%00.json" /etc/caddy/Caddyfile; do ask 404 "$path"; done
for method in POST PUT DELETE PATCH OPTIONS; do ask 405 "/v1/$hash.apk" -X "$method"; done
head=$(curl -sI --max-time 5 "http://$at:8080/v1/$hash.apk" | tr -d '\r')
for line in 'Content-Type: application/vnd.android.package-archive' 'Content-Disposition: attachment' 'X-Content-Type-Options: nosniff' 'Cache-Control: public, max-age=31536000, immutable'; do
	grep -qix "$line" <<< "$head" || { echo "BAD  missing header $line"; bad=1; }
done
grep -qi '^server:' <<< "$head" && { echo "BAD  it says which server it is"; bad=1; }
if docker exec "$box" sh -c 'echo x > /site/x' 2>/dev/null; then echo "BAD  it can write to the files"; bad=1; else echo "ok   it can't change the files"; fi
if docker exec "$box" wget -q -T 3 -O /dev/null http://1.1.1.1/ 2>/dev/null; then echo "BAD  it can reach the internet"; bad=1; else echo "ok   it can't reach the internet"; fi
[ -z "$(docker port "$box")" ] && echo "ok   no open port" || { echo "BAD  it opened a port"; bad=1; }
docker logs "$box" 2>&1 | grep -q "$hash" && { echo "BAD  it logs who asked for what"; bad=1; } || echo "ok   no record of downloads"
exit $bad
