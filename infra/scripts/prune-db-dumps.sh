#!/usr/bin/env bash
# BE-016 (S15P31F104-55) database dump retention. Decision Q1 (2026-10-29): keep dumps 7 days.
#
# Lists (default, dry-run) or deletes (--apply) host database dumps older than RETENTION_DAYS:
#   $DUMP_ROOT/cd/db-auto-bootstrap-*/pre-migration.dump      (CD controller, before migrations)
#   $DUMP_ROOT/cd/ops-228/rehearsal-*/prod-*.dump             (infra/cd/ops rehearsal step)
# together with the "<dump>.sha256" checksum next to it. The newest dump is always kept, whatever
# its age, so a restore point remains. Nothing else is touched (directories, logs, other files).
#
# Run on the production host by a person, dry-run first:
#   sudo bash infra/scripts/prune-db-dumps.sh            # list only
#   sudo bash infra/scripts/prune-db-dumps.sh --apply    # delete what the list showed
# Environment: DUMP_ROOT (default $F104_CONFIG_DIR or /home/ubuntu/.config/ssabangpalbang-f104),
#              RETENTION_DAYS (default 7).
# Exit 1 on a forbidden or missing root, an invalid argument or a failed delete.
# Docs: docs/INF-007_OPERATIONS.md "Backup retention·복원 후 재파기",
#       docs/privacy/DATA_RETENTION_INVENTORY.md 4-2.
set -euo pipefail
umask 077

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# Forbidden-path guard shared with the backup tool (sourcing it only defines its functions).
# shellcheck source=backup-postgres.sh
source "${HERE}/backup-postgres.sh"
if ! declare -F is_forbidden_path >/dev/null; then
  echo "ERROR: forbidden-path guard from backup-postgres.sh is not available." >&2
  exit 1
fi

DUMP_ROOT="${DUMP_ROOT:-${F104_CONFIG_DIR:-/home/ubuntu/.config/ssabangpalbang-f104}}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"

mode="dry-run"
for arg in "$@"; do
  case "${arg}" in
    --apply) mode="apply" ;;
    --dry-run) mode="dry-run" ;;
    *)
      echo "ERROR: unknown argument (use --dry-run or --apply)." >&2
      exit 1
      ;;
  esac
done

if [[ ! "${RETENTION_DAYS}" =~ ^[1-9][0-9]{0,3}$ ]]; then
  echo "ERROR: RETENTION_DAYS must be a whole number of days from 1." >&2
  exit 1
fi

if [[ ! -d "${DUMP_ROOT}" ]]; then
  echo "ERROR: DUMP_ROOT does not exist: ${DUMP_ROOT}" >&2
  exit 1
fi
root="$(cd "${DUMP_ROOT}" && pwd -P)"
if is_forbidden_path "${root}" || [[ "${root}" == *"/var/lib/postgresql"* ]]; then
  echo "ERROR: DUMP_ROOT points to a forbidden path." >&2
  exit 1
fi
if [[ ! -d "${root}/cd" ]]; then
  echo "ERROR: no cd directory under DUMP_ROOT (wrong root?): ${root}" >&2
  exit 1
fi

printf -v now '%(%s)T' -1
limit=$(( RETENTION_DAYS * 86400 ))

echo "PRUNE_MODE=${mode}"
echo "RETENTION_DAYS=${RETENTION_DAYS}"
echo "DUMP_ROOT=${root}"

# Newest first. find -P (default) does not follow symlinked directories or files.
listing="$(find "${root}/cd" -maxdepth 3 -type f \
  \( -path "${root}/cd/db-auto-bootstrap-*/pre-migration.dump" -o -path "${root}/cd/ops-228/rehearsal-*/prod-*.dump" \) \
  -printf '%T@\t%p\n' | sort -rn)"

kept=0
selected=0
deleted=0
failed=0
first=1
while IFS=$'\t' read -r mtime dump; do
  [[ -n "${dump}" ]] || continue
  age=$(( now - ${mtime%.*} ))
  days=$(( age / 86400 ))
  # Each candidate must still resolve inside $root/cd (no symlink escapes) and outside forbidden paths.
  parent="$(cd "$(dirname "${dump}")" && pwd -P)"
  if [[ "${parent}" != "${root}/cd/"* ]] || is_forbidden_path "${parent}" || [[ -L "${dump}" ]]; then
    echo "SKIP outside_root dump=${dump}"
    continue
  fi
  if [[ "${first}" == "1" ]]; then
    first=0
    kept=$(( kept + 1 ))
    echo "KEEP newest age_days=${days} dump=${dump}"
    continue
  fi
  if (( age <= limit )); then
    kept=$(( kept + 1 ))
    echo "KEEP within_retention age_days=${days} dump=${dump}"
    continue
  fi
  selected=$(( selected + 1 ))
  checksum="${dump}.sha256"
  has_checksum="absent"
  [[ -f "${checksum}" && ! -L "${checksum}" ]] && has_checksum="present"
  if [[ "${mode}" != "apply" ]]; then
    echo "WOULD_DELETE age_days=${days} dump=${dump} checksum=${has_checksum}"
    continue
  fi
  if rm -f -- "${dump}" && { [[ "${has_checksum}" != "present" ]] || rm -f -- "${checksum}"; }; then
    deleted=$(( deleted + 1 ))
    echo "DELETED age_days=${days} dump=${dump} checksum=${has_checksum}"
  else
    failed=$(( failed + 1 ))
    echo "DELETE_FAILED dump=${dump}" >&2
  fi
done <<< "${listing}"

echo "SUMMARY kept=${kept} expired=${selected} deleted=${deleted} failed=${failed}"
if [[ "${mode}" != "apply" && "${selected}" -gt 0 ]]; then
  echo "Dry run: nothing deleted. Re-run with --apply to delete the WOULD_DELETE dumps."
fi
if [[ "${failed}" -gt 0 ]]; then
  exit 1
fi
