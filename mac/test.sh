#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
dev=/Library/Developer/CommandLineTools/Library/Developer
exec swift test -Xswiftc -F -Xswiftc "$dev/Frameworks" -Xlinker -F -Xlinker "$dev/Frameworks" \
  -Xlinker -rpath -Xlinker "$dev/Frameworks" -Xlinker -rpath -Xlinker "$dev/usr/lib" "$@"
