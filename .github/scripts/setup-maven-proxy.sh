#!/usr/bin/env bash
#
# Copyright 2026 Intave
#
# This software is licensed under the PolyForm Perimeter License 1.0.0.
# You may use this software for any purpose, except for providing to
# others any product that competes with the software.
#
# A copy of the license is available at:
#   https://polyformproject.org/licenses/perimeter/1.0.0/
#

set -euo pipefail

version=v0.3.5
archive="maven-haste-x86_64-unknown-linux-gnu.tar.gz"
sha256=b7f6b88f45980da6d11526e505fc0a22b2b2a59169dd6bfefc223f9551d0bae0
work_dir="$RUNNER_TEMP/maven-haste"
install_dir="$work_dir/bin"
config="$work_dir/maven-haste.toml"
log="$work_dir/maven-haste.log"

mkdir -p "$install_dir"
gh release download "$version" \
  --repo Leawind/maven-haste \
  --pattern "$archive" \
  --dir "$work_dir"
echo "$sha256  $work_dir/$archive" | sha256sum --check --status
tar -xzf "$work_dir/$archive" -C "$install_dir"
chmod +x "$install_dir/maven-haste"

cat > "$config" <<EOF
[storage]
root = "$work_dir/cache"

[upstream]
connect_timeout = "10s"
read_timeout = "10s"

[[repositories]]
id = "maven-central"
urls = [
  "https://maven-central.storage-download.googleapis.com/maven2/",
  "https://repo.papermc.io/repository/central-releases/",
  "https://repo.maven.apache.org/maven2/"
]
EOF

nohup "$install_dir/maven-haste" run --config "$config" > "$log" 2>&1 < /dev/null &

for attempt in {1..30}; do
  if curl --fail --silent http://127.0.0.1:8080/api/v1/health > /dev/null; then
    echo "ORG_GRADLE_PROJECT_mavenCentralMirror=http://127.0.0.1:8080/maven" >> "$GITHUB_ENV"
    exit 0
  fi
  sleep 1
done

cat "$log"
echo "::error::Maven Haste did not become healthy"
exit 1
