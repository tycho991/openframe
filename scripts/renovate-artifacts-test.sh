#!/usr/bin/env bash
# Table tests for check_generated in .github/workflows/renovate-artifacts.yml, the allowlist of the push job: which
# staged changes the workflow may commit to a Renovate branch. The function is cut out of the workflow between its
# "# >>> check_generated" and "# <<< check_generated" lines, so the test runs exactly what the workflow runs. Each case
# stages a change in a throwaway repository and expects the function to pass or fail.
#
# Needs git and bash only: scripts/renovate-artifacts-test.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
workflow="$root/.github/workflows/renovate-artifacts.yml"
body=$(sed -n "/# >>> check_generated /,/# <<< check_generated\$/p" "$workflow" | sed 's/^          //')
[ -n "$body" ] || { echo "Function check_generated not found in $workflow" >&2; exit 1; }
eval "$body"

repo=$(mktemp -d)
trap 'rm -rf "$repo"' EXIT
cd "$repo"
git init -q
git config user.name test
git config user.email test@example.com
mkdir -p gradle .agents/skills/openspec-propose .claude/skills .claude/commands/opsx
echo old > gradle/verification-metadata.xml
echo skill > .agents/skills/openspec-propose/SKILL.md
ln -s ../../.agents/skills/openspec-propose .claude/skills/openspec-propose
echo command > .claude/commands/opsx/propose.md
echo code > build.gradle.kts
git add -A
git commit -q -m base

failures=0
# expect pass|fail, a description, then a shell snippet that changes the working tree.
case_() {
  local expect=$1 name=$2 change=$3 result
  git reset -q --hard
  git clean -qfdx
  eval "$change"
  git add -A
  if check_generated 2>/dev/null; then result=pass; else result=fail; fi
  if [ "$result" = "$expect" ]; then
    echo "ok   $name"
  else
    echo "FAIL $name: expected $expect, got $result"
    failures=$((failures + 1))
  fi
}

case_ pass "nothing staged" ':'
case_ pass "new checksums" 'echo new > gradle/verification-metadata.xml'
case_ pass "updated skill" 'echo new > .agents/skills/openspec-propose/SKILL.md'
case_ pass "new OpenSpec skill with its link" '
  mkdir .agents/skills/openspec-verify-change && echo s > .agents/skills/openspec-verify-change/SKILL.md
  ln -s ../../.agents/skills/openspec-verify-change .claude/skills/openspec-verify-change'
case_ pass "router skill with a reference" '
  mkdir -p .agents/skills/openspec/references && echo s > .agents/skills/openspec/SKILL.md
  echo r > .agents/skills/openspec/references/answers.md'
case_ pass "target file" 'echo claude > .agents/skills/.openspec-target'
case_ pass "removed skill and link" 'rm -r .agents/skills/openspec-propose .claude/skills/openspec-propose'
case_ pass "removed OpenSpec 1 command" 'rm .claude/commands/opsx/propose.md'
case_ fail "new OpenSpec 1 command" 'echo c > .claude/commands/opsx/apply.md'
case_ fail "changed OpenSpec 1 command" 'echo changed > .claude/commands/opsx/propose.md'
case_ fail "skill of another name" 'mkdir .agents/skills/helper && echo s > .agents/skills/helper/SKILL.md'
case_ fail "link of another name" 'ln -s ../../.agents/skills/openspec-propose .claude/skills/helper'
case_ fail "link to another skill" '
  mkdir .agents/skills/openspec-explore && echo s > .agents/skills/openspec-explore/SKILL.md
  ln -s ../../.agents/skills/openspec-propose .claude/skills/openspec-explore'
case_ fail "link out of the repository" 'ln -s /etc .claude/skills/openspec-explore'
case_ fail "executable skill file" 'chmod +x .agents/skills/openspec-propose/SKILL.md'
case_ fail "other file in a skill" 'echo x > .agents/skills/openspec-propose/run.sh'
case_ fail "build file" 'echo changed > build.gradle.kts'
case_ fail "removed build file" 'rm build.gradle.kts'
case_ fail "workflow" 'mkdir -p .github/workflows && echo x > .github/workflows/x.yml'

if [ "$failures" -gt 0 ]; then
  echo "$failures case(s) failed" >&2
  exit 1
fi
