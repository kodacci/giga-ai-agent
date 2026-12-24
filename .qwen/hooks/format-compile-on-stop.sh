#!/usr/bin/env bash
# Stop hook: exit 2 feeds errors back to the agent; skip when no Java/pom changes or already continuing from a stop hook.
input=$(cat)
if echo "$input" | grep -Eq '"stop_hook_active"[[:space:]]*:[[:space:]]*true'; then
  exit 0
fi
git status --porcelain | grep -qE '\.(java|xml)$' || exit 0
if ! out=$(./mvnw -q -DskipTests spotless:apply compile 2>&1); then
  echo "$out" >&2
  exit 2
fi
