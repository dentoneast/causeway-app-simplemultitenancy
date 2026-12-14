#!/usr/bin/env bash
#
# appspace-generate.sh
#
# Generates per-appspace provisioning scripts and instructions (plan 4C, "Provisioning generator").
#
# Output, for slug <slug>, in <out>/<slug>/ (default: ./generated/<slug>/, which is git-ignored):
#   01-registry.sql      registers the appspace (if absent) and applies plan, expiry and grace
#   02-memberships.sql   grants the requested memberships (membership-grant.sql)
#   03-verify.sql        read-only checks: registry row, resolver output, runtime grants
#   INSTRUCTIONS.md      ordered operator steps; environment variable NAMES only, never values
#   manifest.json        inputs, generator revision, time and SHA-256 of each generated file
#
# The generated SQL calls the existing scripts (appspace-provision.sql, appspace-plan-change.sql,
# membership-grant.sql) with \ir, so their logic is not copied. Templates are in ./templates/.
#
# Usage:
#   appspace-generate.sh --slug acme --display-name 'Acme Ltd' --plan STANDARD \
#       [--grace-days 14] [--valid-until 2027-06-30T23:59:59Z | none] \
#       [--member alice:APPSPACE_ADMIN] [--member bob] \
#       [--out DIR] [--force] [--dry-run]
#
# Options:
#   --slug           required. Lower-case slug (same rule as the table CHECK). Reserved slugs are refused.
#   --display-name   required. 1-120 characters: letters, digits, space and . , & ( ) _ -
#   --plan           required. A plan code in appspaces_control.appspace_plan (for example STANDARD)
#   --grace-days     optional. 0-365. Omitted = unchanged (14 for a new appspace)
#   --valid-until    optional. ISO 8601 with offset, or 'none'. Omitted = unchanged (no expiry for a new appspace)
#   --member         optional, repeatable. user[:ROLE]. ROLE defaults to APPSPACE_MEMBER
#   --out            optional. Base folder for output (default: <this folder>/generated)
#   --force          optional. Replace an existing output folder for this slug
#   --dry-run        print what would be generated; write nothing
#
# Security: values are validated against strict patterns before they are written into SQL, and no
# password, token or .env value is read or written. Connection settings are named in INSTRUCTIONS.md only.
#

set -euo pipefail

GENERATOR_REV="$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --short HEAD 2>/dev/null || echo unknown)"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TEMPLATE_DIR="$SCRIPT_DIR/templates"

die() { echo "appspace-generate: $*" >&2; exit 1; }

usage() { sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; }

SLUG=""; DISPLAY_NAME=""; PLAN_CODE=""; GRACE_DAYS=""; VALID_UNTIL=""
OUT_BASE="$SCRIPT_DIR/generated"; FORCE=0; DRY_RUN=0
MEMBERS=()

while (($#)); do
    case "$1" in
        --slug)           SLUG="${2-}"; shift 2 ;;
        --display-name)   DISPLAY_NAME="${2-}"; shift 2 ;;
        --plan)           PLAN_CODE="${2-}"; shift 2 ;;
        --grace-days)     GRACE_DAYS="${2-}"; shift 2 ;;
        --valid-until)    VALID_UNTIL="${2-}"; shift 2 ;;
        --member)         MEMBERS+=("${2-}"); shift 2 ;;
        --out)            OUT_BASE="${2-}"; shift 2 ;;
        --force)          FORCE=1; shift ;;
        --dry-run)        DRY_RUN=1; shift ;;
        -h|--help)        usage; exit 0 ;;
        *)                die "unknown option: $1 (see --help)" ;;
    esac
done

# ---- validation -------------------------------------------------------------------------------------

[[ -n "$SLUG" ]] || die "--slug is required"
[[ "$SLUG" =~ ^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$ ]] || die "slug must be lower-case letters, digits and hyphens (1-63, no leading or trailing hyphen)"
case "$SLUG" in
    www|api|admin|app|static|assets|login|logout|health|actuator|default)
        die "slug \"$SLUG\" is reserved" ;;
esac

re_display='^[A-Za-z0-9][A-Za-z0-9 .,&()_-]{0,119}$'
[[ -n "$DISPLAY_NAME" ]] || die "--display-name is required"
[[ "$DISPLAY_NAME" =~ $re_display ]] || die "display name: 1-120 characters from letters, digits, space and . , & ( ) _ - (no quotes)"

[[ -n "$PLAN_CODE" ]] || die "--plan is required"
[[ "$PLAN_CODE" =~ ^[A-Z][A-Z0-9_]{1,31}$ ]] || die "plan code must look like STANDARD (upper case, digits, underscore)"

if [[ -n "$GRACE_DAYS" ]]; then
    [[ "$GRACE_DAYS" =~ ^[0-9]{1,3}$ ]] && ((GRACE_DAYS <= 365)) || die "--grace-days must be 0-365"
fi

VALID_UNTIL_TEXT="not set by this generation (unchanged; no expiry for a new appspace)"
if [[ -n "$VALID_UNTIL" ]]; then
    if [[ "$VALID_UNTIL" != "none" ]]; then
        [[ "$VALID_UNTIL" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(Z|[+-][0-9]{2}:[0-9]{2})$ ]] \
            || die "--valid-until must be ISO 8601 with offset (for example 2027-06-30T23:59:59Z) or 'none'"
    fi
    VALID_UNTIL_TEXT="$VALID_UNTIL"
fi

GRACE_DAYS_TEXT="unchanged (registry default 14 for a new appspace)"
[[ -n "$GRACE_DAYS" ]] && GRACE_DAYS_TEXT="$GRACE_DAYS days (reads allowed, writes refused during grace)"

MEMBER_USERS=(); MEMBER_ROLES=()
for m in "${MEMBERS[@]}"; do
    user="${m%%:*}"
    role="APPSPACE_MEMBER"
    [[ "$m" == *:* ]] && role="${m#*:}"
    [[ "$user" =~ ^[A-Za-z0-9._@-]{1,255}$ ]] || die "member user name \"$user\" has unsupported characters"
    case "$role" in
        APPSPACE_ADMIN|APPSPACE_MEMBER|APPSPACE_VIEWER) ;;
        *) die "member role \"$role\" must be APPSPACE_ADMIN, APPSPACE_MEMBER or APPSPACE_VIEWER" ;;
    esac
    MEMBER_USERS+=("$user"); MEMBER_ROLES+=("$role")
done

# ---- output location --------------------------------------------------------------------------------

TARGET="$OUT_BASE/$SLUG"
if [[ -e "$TARGET" && "$FORCE" -ne 1 && "$DRY_RUN" -ne 1 ]]; then
    die "$TARGET already exists; use --force to replace it"
fi
# Path from the output folder to this folder, for \ir in the generated files.
SCRIPTS_REL="$(realpath -m --relative-to="$TARGET" "$SCRIPT_DIR")"
[[ "$SCRIPTS_REL" == "" ]] && SCRIPTS_REL="."

NOW_UTC="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

# ---- rendering --------------------------------------------------------------------------------------

# Escapes a value for use as a sed replacement with the | delimiter.
esc() { printf '%s' "$1" | sed -e 's/[\\|&]/\\&/g'; }

# render <template> KEY VALUE [KEY VALUE ...]   writes the rendered template to stdout.
render() {
    local tmpl="$1"; shift
    local -a args=()
    while (($#)); do
        args+=(-e "s|{{$1}}|$(esc "$2")|g")
        shift 2
    done
    sed "${args[@]}" "$tmpl"
}

COMMON=(
    SLUG "$SLUG"
    DISPLAY_NAME "$DISPLAY_NAME"
    PLAN_CODE "$PLAN_CODE"
    GRACE_DAYS "$GRACE_DAYS"
    VALID_UNTIL "$VALID_UNTIL"
    GENERATED_AT "$NOW_UTC"
    GENERATOR_REV "$GENERATOR_REV"
    SCRIPTS_REL "$SCRIPTS_REL"
    GRACE_DAYS_TEXT "$GRACE_DAYS_TEXT"
    VALID_UNTIL_TEXT "$VALID_UNTIL_TEXT"
    MEMBER_COUNT "${#MEMBER_USERS[@]}"
)

if ((DRY_RUN)); then
    echo "appspace-generate (dry run): nothing written"
    echo "  slug=$SLUG plan=$PLAN_CODE grace=${GRACE_DAYS:-unchanged} valid_until=${VALID_UNTIL:-unchanged}"
    echo "  target folder: $TARGET"
    echo "  members: ${#MEMBER_USERS[@]}"
    for f in 01-registry.sql 02-memberships.sql 03-verify.sql INSTRUCTIONS.md manifest.json; do
        echo "  would write: $TARGET/$f"
    done
    exit 0
fi

rm -rf "$TARGET"
mkdir -p "$TARGET"

render "$TEMPLATE_DIR/01-registry.sql.tmpl" "${COMMON[@]}" > "$TARGET/01-registry.sql"

render "$TEMPLATE_DIR/02-memberships.sql.tmpl" "${COMMON[@]}" > "$TARGET/02-memberships.sql"
for i in "${!MEMBER_USERS[@]}"; do
    render "$TEMPLATE_DIR/02-membership-block.sql.tmpl" "${COMMON[@]}" \
        USERNAME "${MEMBER_USERS[$i]}" ROLE "${MEMBER_ROLES[$i]}" >> "$TARGET/02-memberships.sql"
done
if ((${#MEMBER_USERS[@]} == 0)); then
    echo "-- No memberships requested. Add users with --member and regenerate." >> "$TARGET/02-memberships.sql"
fi

render "$TEMPLATE_DIR/03-verify.sql.tmpl" "${COMMON[@]}" > "$TARGET/03-verify.sql"

render "$TEMPLATE_DIR/INSTRUCTIONS.md.tmpl" "${COMMON[@]}" > "$TARGET/INSTRUCTIONS.md"

# ---- manifest ---------------------------------------------------------------------------------------

members_json=""
for i in "${!MEMBER_USERS[@]}"; do
    [[ -n "$members_json" ]] && members_json+=", "
    members_json+="{\"username\": \"${MEMBER_USERS[$i]}\", \"role\": \"${MEMBER_ROLES[$i]}\"}"
done

json_or_null() { if [[ -n "$1" ]]; then printf '"%s"' "$1"; else printf 'null'; fi; }

{
    echo "{"
    echo "  \"slug\": \"$SLUG\","
    echo "  \"display_name\": \"$DISPLAY_NAME\","
    echo "  \"plan_code\": \"$PLAN_CODE\","
    echo "  \"valid_until\": $(json_or_null "$VALID_UNTIL"),"
    echo "  \"grace_days\": $(if [[ -n "$GRACE_DAYS" ]]; then echo "$GRACE_DAYS"; else echo null; fi),"
    echo "  \"memberships\": [$members_json],"
    echo "  \"generated_at\": \"$NOW_UTC\","
    echo "  \"generator_revision\": \"$GENERATOR_REV\","
    echo "  \"files\": {"
    files=(01-registry.sql 02-memberships.sql 03-verify.sql INSTRUCTIONS.md)
    for i in "${!files[@]}"; do
        sep=","; ((i == ${#files[@]} - 1)) && sep=""
        printf '    "%s": "%s"%s\n' "${files[$i]}" "$(sha256sum "$TARGET/${files[$i]}" | cut -d' ' -f1)" "$sep"
    done
    echo "  }"
    echo "}"
} > "$TARGET/manifest.json"

echo "generated $TARGET"
echo "  01-registry.sql  02-memberships.sql  03-verify.sql  INSTRUCTIONS.md  manifest.json"
