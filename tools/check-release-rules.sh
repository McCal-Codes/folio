#!/usr/bin/env bash
# Checks a change against the parts of the releases standard a machine can see (docs/standards/releases.md).
#
#   bash tools/check-release-rules.sh [base-ref]        # default base: origin/main
#
# Eight rules. REL-7 and REL-13 were both broken in the week the standard was written; REL-5 on 28 Sep 2026; REL-4b
# became "the same app" on 2 Oct 2026, so a fix to a tool or a note no longer waits a whole release:
#
#   REL-4b  A stable ships the same app as the last beta of its version: what goes into the APK matches that beta's
#           tag, apart from the version, the roadmap and the notes.
#
#   REL-14b A stable's own roadmap section has no item still Building or Planned: each is done or moved.
#
#   REL-31  The roadmap tells the truth about tags (only checked when roadmap.json changes): a release section whose
#           items are all done names a release whose stable tag exists, and an item marked beta belongs to a release that
#           has a beta tag. "Shipped" means tagged, not merged.
#
#   REL-5   No AI attribution: no co-author, credit line or robot footer in a commit or the description, and no
#           branch named after a tool. Not waivable.
#
#   REL-7   A change to what ships adds its own line to the Unreleased notes, in the same pull request: a file under
#           changelog.d/ (ADR 0014) or a line in the Unreleased section of CHANGELOG.md, either counts. Notes written
#           later, or on a branch of their own, are how one version ends up meaning two different things. Every note
#           waiting in changelog.d/ must also pass `tools/changelog.py check`.
#
#   REL-37  No tracked text file is stored with CRLF (.gitattributes keeps them LF), and the Unreleased notes do not hold
#           the same bullet twice, the duplicate a union merge of CHANGELOG.md can leave. Not waivable.
#
#   REL-13  The version bump is its own commit and touches only the version, the notes, the roadmap and the release
#           doc, and nothing is left waiting in changelog.d/ (collect it first, so the tag's CHANGELOG.md holds it all). A pull request that moves folioVersion and changes code at the same time hides the release in a
#           feature diff.
#
#   REL-44  A version bump comes after the previous version's retrospective, in docs/releases/retrospectives/. Not
#           waivable: the label that excuses a deliberate exception should not also excuse skipping what it taught.
#
# REL-7, REL-13 and REL-4b can be waived by labelling the pull request, so the escape hatch is visible in the pull
# request rather than hidden in someone's shell:
#
#   no-changelog        this change is invisible to users (REL-9), so it gets no line
#   release-exception   this really is a release and a change together, or a stable that differs from its beta,
#                       and that was deliberate
#
# Locally, set them as environment variables: PR_LABELS="no-changelog" bash tools/check-release-rules.sh
set -uo pipefail
# The repository you are standing in, so this reads the right tree when it is run from one worktree against another.
cd "$(git rev-parse --show-toplevel 2>/dev/null)" 2>/dev/null || cd "$(dirname "$0")/.."

base=${1:-origin/main}
labels=${PR_LABELS:-}
failed=0

fail() { printf '\n\033[31mFAILED\033[0m  %s\n' "$1"; failed=1; }
pass() { printf '\033[32mok\033[0m      %s\n' "$1"; }
skip() { printf '\033[33mskipped\033[0m %s\n' "$1"; }

if ! git rev-parse --verify --quiet "$base" >/dev/null; then
    echo "Base ref '$base' not found. Fetch it first, or pass one that exists." >&2
    exit 2
fi

merge_base=$(git merge-base "$base" HEAD)

# REL-5: no AI attribution in commits, the branch name or the pull request. Narrow on purpose: Folio has an "Ask
# Claude" search button, so the name alone is fine; a credit line, a co-author or an agent-named branch is not.
# No label waives this one.
ai_credit='co-authored-by:.*(anthropic|openai|claude|copilot|codex|chatgpt|gemini|cursor)|generated (with|by) \[?(claude|chatgpt|copilot|codex|cursor|gemini)|claude\.com/claude-code|claude\.ai/code|🤖'
credited=$(git log --format='%h %B' "$merge_base..HEAD" | grep -iE "$ai_credit" || true)
branch=${PR_BRANCH:-$(git rev-parse --abbrev-ref HEAD)}
if [[ -n "$credited" ]]; then
    fail "REL-5  a commit credits an AI tool:
$(echo "$credited" | head -5 | sed 's/^/          /')
        Reword the commit without it (git commit --amend, or rebase and reword)."
elif grep -qiE '^(claude|codex|copilot|cursor)[/-]|(^|[/-])agent-' <<< "$branch"; then
    fail "REL-5  the branch '$branch' is named after a tool or an agent. Name it after the change."
elif grep -qiE "$ai_credit" <<< "${PR_BODY:-}"; then
    fail "REL-5  the pull request description credits an AI tool. Edit it out."
else
    pass "REL-5  no AI credit in the commits, the branch name or the description"
fi

# REL-37: line endings and the merge duplicate. .gitattributes stores every text file with LF, so a text file stored
# with CRLF (or a mix) means a tool rewrote it whole and the diff is unreadable. A path marked -text or binary is left
# alone on purpose. CHANGELOG.md, docs/in-flight.md and docs/dev-notes.md merge with git's union driver, which keeps
# both sides when they change the same line, so the Unreleased notes must not hold two identical bullets.
crlf=$(git ls-files --eol | awk -F'\t' '{ split($1, f, " "); if ((f[1] == "i/crlf" || f[1] == "i/mixed") && $1 !~ /attr\/-text/) print $2 }')
if [[ -n "$crlf" ]]; then
    fail "REL-37 $(echo "$crlf" | wc -l | tr -d ' ') tracked text file(s) are stored with CRLF:
$(echo "$crlf" | head -5 | sed 's/^/          /')
        Convert them to LF (git add --renormalize <path> after .gitattributes is in place), or mark the path -text there
        if its exact bytes matter."
else
    pass "REL-37 every tracked text file is stored with LF"
fi
duplicates=$(git show HEAD:CHANGELOG.md 2>/dev/null | awk '
    /^## \[/ { inside = ($0 ~ /Unreleased/); next }
    inside && /^- / { if (seen[$0]++) print substr($0, 1, 100) }')
if [[ -n "$duplicates" ]]; then
    fail "REL-37 the Unreleased notes in CHANGELOG.md hold the same bullet twice (a union merge keeps both versions):
$(echo "$duplicates" | head -5 | sed 's/^/          /')
        Delete the extra copy."
else
    pass "REL-37 no bullet appears twice in the Unreleased notes"
fi

changed=$(git diff --name-only "$merge_base" HEAD)
if [[ -z "$changed" ]]; then
    echo "Nothing changed against $base."
    exit 0
fi

has_label() { [[ ",$labels," == *",$1,"* ]]; }

# `grep -q` closes the pipe early, which makes `git show` die of SIGPIPE, which `pipefail` reads as failure. So read
# each file into a variable first and match against that.
changelog_at() { git show "$1:CHANGELOG.md" 2>/dev/null || true; }

# The Unreleased notes at a revision: lines in the "## [x.y.z] - Unreleased" section of CHANGELOG.md plus lines in
# changelog.d/, counted by the one tool that knows the format (tools/changelog.py, ADR 0014).
unreleased_bullets() { python3 tools/changelog.py count --ref "$1"; }
pending_notes() { git ls-tree --name-only "$1:changelog.d" 2>/dev/null | grep -E '\.md$' | grep -vx 'README.md' || true; }
has_unreleased() {
    grep -qE '^## \[[^]]+\] - Unreleased' <<< "$(changelog_at "$1")"
}

version_at() {
    git show "$1:app/build.gradle.kts" 2>/dev/null | sed -n 's/^val folioVersion = "\(.*\)"$/\1/p'
}

old_version=$(version_at "$merge_base")
new_version=$(version_at HEAD)
version_changed=no
[[ -n "$new_version" && "$old_version" != "$new_version" ]] && version_changed=yes

# REL-7: what ships gets a line. The roadmap is a list of plans rather than a change to what Folio does, and it is
# edited whenever a plan moves, so it does not count as shipping something; REL-14 is what governs it.
ships=$(echo "$changed" | grep -E '^(app|market)/src/main/' | grep -v '^app/src/main/assets/roadmap\.json$' || true)
if [[ -z "$ships" ]]; then
    skip "REL-7  nothing under app/src/main or market/src/main changed"
elif has_label no-changelog; then
    skip "REL-7  waived by the no-changelog label"
elif [[ "$version_changed" == yes ]]; then
    skip "REL-7  this is a version bump; REL-13 below covers it"
elif ! has_unreleased HEAD; then
    fail "REL-7  CHANGELOG.md has no '## [x.y.z] - Unreleased' section to add to.
        Open one for the next version and put this change's line in it."
else
    before=$(unreleased_bullets "$merge_base")
    after=$(unreleased_bullets HEAD)
    if (( after > before )); then
        pass "REL-7  $((after - before)) line(s) added to the Unreleased notes"
    else
        fail "REL-7  this changes what ships but adds no line to the Unreleased notes.
        Changed: $(echo "$ships" | head -3 | tr '\n' ' ')$([[ $(echo "$ships" | wc -l) -gt 3 ]] && echo '…')
        Add a file under changelog.d/ (see changelog.d/README.md) or a line to the Unreleased section of
        CHANGELOG.md saying what a person will see, or label the pull request no-changelog if they will see nothing."
    fi
fi

# REL-7 also: every waiting note is well formed and written once, whatever this change touched, since a broken note
# breaks What's New in every dev build made after it.
if [[ -z "$(pending_notes HEAD)" ]]; then
    skip "REL-7  no notes waiting in changelog.d/"
elif problems=$(python3 tools/changelog.py check 2>&1); then
    pass "REL-7  the notes in changelog.d/ are well formed and written once"
else
    fail "REL-7  a note in changelog.d/ needs fixing:
$(echo "$problems" | head -6 | sed 's/^/          /')
        Fix it as the message says; python3 tools/changelog.py check runs this alone."
fi

# REL-13: the version bump is its own commit.
if [[ "$version_changed" != yes ]]; then
    skip "REL-13 folioVersion is unchanged ($old_version)"
elif has_label release-exception; then
    skip "REL-13 waived by the release-exception label"
else
    stray=$(echo "$changed" | grep -vE '^(app/build\.gradle\.kts|CHANGELOG\.md|changelog\.d/|app/src/main/assets/roadmap\.json|docs/)' || true)
    waiting=$(pending_notes HEAD)
    if [[ -n "$waiting" ]]; then
        fail "REL-13 folioVersion moves to $new_version while notes still wait in changelog.d/:
$(echo "$waiting" | head -5 | sed 's/^/          changelog.d\//')
        Run python3 tools/changelog.py collect before the bump, so the tagged CHANGELOG.md holds every line."
    elif [[ -z "$stray" ]]; then
        pass "REL-13 version bump $old_version to $new_version, and nothing else"
    else
        fail "REL-13 folioVersion moves to $new_version in a pull request that also changes:
$(echo "$stray" | head -5 | sed 's/^/          /')
        Land the change first, then bump the version on its own, so the release is one reviewable diff."
    fi
fi

# REL-44: the previous version's retrospective exists before the next version is bumped, so the next release starts
# from what the last one taught (REL-44a). Beta 10 began without beta 9's. No label waives this one.
if [[ "$version_changed" != yes || -z "$old_version" ]]; then
    skip "REL-44 folioVersion is unchanged"
elif git cat-file -e "HEAD:docs/releases/retrospectives/$old_version.md" 2>/dev/null; then
    pass "REL-44 $old_version has its retrospective"
else
    fail "REL-44 folioVersion moves to $new_version but $old_version has no retrospective.
        Write docs/releases/retrospectives/$old_version.md from the template in that folder's README.md, with its
        lessons and actions, and land it before the bump."
fi

# REL-14b: a stable's own roadmap section has nothing left Building or Planned. The roadmap is read from `main` by every
# install, so a stable that leaves its own items open tells people the release is still coming.
if [[ "$version_changed" != yes || "$new_version" == *-* ]]; then
    skip "REL-14b not a stable release"
else
    section=$(echo "${new_version%%-*}" | cut -d. -f1-3)
    still_open=$(git show HEAD:app/src/main/assets/roadmap.json 2>/dev/null | python3 -c '
import json, sys
section = sys.argv[1]
try:
    data = json.load(sys.stdin)
except ValueError:
    print("(roadmap.json is not valid JSON)"); sys.exit(0)
for s in data.get("sections", []):
    if s.get("release") == section:
        for i in s.get("items", []):
            if i.get("status") in ("building", "planned"):
                print("%s (%s)" % (i.get("title"), i.get("status")))
' "$section")
    if has_label release-exception; then
        skip "REL-14b waived by the release-exception label"
    elif [[ -z "$still_open" ]]; then
        pass "REL-14b the $section roadmap section has nothing still Building or Planned"
    else
        fail "REL-14b the $section roadmap section still lists open items on a stable:
$(echo "$still_open" | head -6 | sed 's/^/          /')
        Mark each one done, or move it to the release it now belongs to, in the version bump."
    fi
fi

# REL-4b: a stable ships the same app as the last beta of its version. Only what is built into the APK is compared:
# the code and resources under app/ and market/, the Market's built-in source and the Gradle setup. The version, the roadmap and the notes move in
# the bump itself (REL-13); docs, tools and tests may change after the beta, since nobody installs them.
if [[ "$version_changed" != yes || "$new_version" == *-* ]]; then
    skip "REL-4b not a stable release"
else
    tags=$(git tag -l --sort=-v:refname "v${new_version}-beta.*")
    last_beta=${tags%%$'\n'*}
    if [[ -z "$last_beta" ]]; then
        skip "REL-4b no beta of $new_version is tagged to compare with"
    elif has_label release-exception; then
        skip "REL-4b waived by the release-exception label"
    else
        # docs/sdk/source is in the list because the APK bundles it: it is the Market's built-in source.
        app_paths=(app/src/main app/src/release market/src/main docs/sdk/source app/build.gradle.kts market/build.gradle.kts
            build.gradle.kts settings.gradle.kts gradle.properties gradle app/proguard-rules.pro)
        moved=$(git diff --name-only "$last_beta" HEAD -- "${app_paths[@]}" \
            | grep -vE '^(app/build\.gradle\.kts|app/src/main/assets/roadmap\.json)$' || true)
        # The app's build file may differ from the beta's only in the version line and the release candidate's mark
        # (REL-49), which the stable sets back to false.
        build_lines=$(git diff -U0 "$last_beta" HEAD -- app/build.gradle.kts | grep -E '^[+-][^+-]' || true)
        if [[ -n "$build_lines" ]] && grep -qvE '^[+-]val (folioVersion|folioReleaseCandidate) = ' <<< "$build_lines"; then
            moved=$(printf '%s\n%s' "$moved" "app/build.gradle.kts, beyond the version" | sed '/^$/d')
        fi
        if [[ -z "$moved" ]]; then
            pass "REL-4b $new_version ships the same app as $last_beta"
        else
            fail "REL-4b $new_version would not ship the same app as $last_beta. Changed since it:
$(echo "$moved" | head -5 | sed 's/^/          /')
        Put it out as another beta first (REL-16), so what goes out stable has been out as a beta."
        fi
    fi
fi

# REL-31: the roadmap says only what the tags say. Every install reads roadmap.json from `main`, so an item marked done
# for a release nobody can install, or in a beta that was never tagged, is a promise the page cannot keep.
if git diff --quiet "$merge_base..HEAD" -- app/src/main/assets/roadmap.json; then
    skip "REL-31 roadmap.json is unchanged"
elif has_label release-exception; then
    skip "REL-31 waived by the release-exception label"
else
    untagged=$(git show HEAD:app/src/main/assets/roadmap.json 2>/dev/null | python3 -c '
import json, subprocess, sys
tags = set(subprocess.run(["git", "tag", "--list"], capture_output=True, text=True).stdout.split())
try:
    data = json.load(sys.stdin)
except ValueError:
    print("(roadmap.json is not valid JSON)"); sys.exit(0)
for s in data.get("sections", []):
    release = s.get("release")
    items = s.get("items", [])
    if not release or not items:
        continue
    if all(i.get("status") == "done" for i in items) and "v" + release not in tags:
        print("%s: every item is done but there is no v%s tag" % (release, release))
    if any(i.get("beta") for i in items) and not any(t.startswith("v" + release + "-beta.") for t in tags):
        print("%s: an item is marked beta but there is no v%s-beta.N tag" % (release, release))
')
    if [[ -z "$untagged" ]]; then
        pass "REL-31 the roadmap's done and beta marks match the tags"
    else
        fail "REL-31 the roadmap says more than the tags do:
$(echo "$untagged" | head -6 | sed 's/^/          /')
        Tag the release (or its beta) first, or mark the items building or planned until it is."
    fi
fi

exit $failed
