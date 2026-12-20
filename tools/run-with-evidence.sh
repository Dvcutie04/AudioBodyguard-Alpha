#!/usr/bin/env bash
# Capture reproducible Android emulator evidence around a command.
# Usage: tools/run-with-evidence.sh <evidence-dir> -- <command> [args...]
set -uo pipefail

if [[ $# -lt 3 || "$2" != "--" ]]; then
  echo "usage: $0 <evidence-dir> -- <command> [args...]" >&2
  exit 64
fi

evidence_dir="$1"
shift 2
mkdir -p "$evidence_dir"
built_apk="native/android/app/build/outputs/apk/debug/app-debug.apk"
provenance="$evidence_dir/provenance.txt"

capture() {
  local label="$1"
  shift
  if ! "$@" >"$evidence_dir/$label" 2>&1; then
    printf 'capture_failed=%s\n' "$label" >>"$provenance"
  fi
}

sha256_file() {
  if [[ -f "$1" ]]; then sha256sum "$1" | awk '{print $1}'; else printf 'unavailable'; fi
}

{
  printf 'github_sha=%s\n' "${GITHUB_SHA:-unavailable}"
  printf 'git_head=%s\n' "$(git rev-parse HEAD 2>/dev/null || printf unavailable)"
  printf 'built_apk=%s\n' "$built_apk"
  printf 'built_apk_sha256=%s\n' "$(sha256_file "$built_apk")"
} >"$provenance"

command_status=0
"$@" || command_status=$?

pm_output="$(adb shell pm path com.aqss.bodyguard.prototype 2>&1)"
printf '%s\n' "$pm_output" >"$evidence_dir/pm-path.txt"
if [[ "$pm_output" != package:* ]]; then
  printf 'capture_failed=pm_path\n' >>"$provenance"
else
  installed_path="${pm_output#package:}"
  installed_path="${installed_path%%$'\n'*}"
  if adb pull "$installed_path" "$evidence_dir/base.apk" >/dev/null 2>&1; then
    installed_hash="$(sha256_file "$evidence_dir/base.apk")"
    built_hash="$(sha256_file "$built_apk")"
    printf 'installed_apk_hashed=base.apk\n' >>"$provenance"
    printf 'installed_apk_sha256=%s\n' "$installed_hash" >>"$provenance"
    if [[ "$installed_hash" == "$built_hash" && "$built_hash" != unavailable ]]; then
      printf 'installed_matches_built=true\n' >>"$provenance"
    else
      printf 'installed_matches_built=false\n' >>"$provenance"
    fi
  else
    printf 'capture_failed=installed_apk_pull\n' >>"$provenance"
  fi
fi

capture startup-diag.txt adb logcat -d -v threadtime -s AQSSStartupDiag:I '*:S'
printf 'command_exit_status=%s\n' "$command_status" >>"$provenance"
exit "$command_status"
