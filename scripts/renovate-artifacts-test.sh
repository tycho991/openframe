#!/usr/bin/env bash
# Table tests for two functions of .github/workflows/renovate-artifacts.yml. Each is cut out of the workflow between its
# "# >>> <name>" and "# <<< <name>" lines, so the test runs exactly what the workflow runs.
#
# - check_generated, the allowlist of the push job: which staged changes the workflow may commit to a Renovate branch.
#   Each case stages a change in a throwaway repository and expects the function to pass or fail.
# - run_conclusion, which the report job waits with: each case plays the answers of a fake `gh`.
#
# Needs git and bash only: scripts/renovate-artifacts-test.sh
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
workflow="$root/.github/workflows/renovate-artifacts.yml"
for function in check_generated run_conclusion; do
  body=$(sed -n "/# >>> $function /,/# <<< $function\$/p" "$workflow" | sed 's/^          //')
  [ -n "$body" ] || { echo "Function $function not found in $workflow" >&2; exit 1; }
  eval "$body"
done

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

# `gh run view` gives one line of $answers after the other, the last one again and again; "error" fails. `gh run watch`
# always fails, as after a lost request: it must not decide anything.
answers="$repo/.git/answers"
gh() {
  local line
  [ "$2" = view ] || return 1
  line=$(head -n 1 "$answers")
  if [ "$(wc -l < "$answers")" -gt 1 ]; then sed -i 1d "$answers"; fi
  [ "$line" != error ] || return 1
  echo "$line"
}
sleep() { :; }
export REPOSITORY=example/repo

# expected output ("fails" if the function fails), a description, then the answers.
conclusion_() {
  local expect=$1 name=$2 result
  shift 2
  printf '%s\n' "$@" > "$answers"
  result=$(run_conclusion 1) || result=fails
  if [ "$result" = "$expect" ]; then
    echo "ok   $name"
  else
    echo "FAIL $name: expected $expect, got $result"
    failures=$((failures + 1))
  fi
}

conclusion_ success "passed run although the watch failed" "completed success"
conclusion_ failure "failed run" "completed failure"
conclusion_ cancelled "cancelled run" "completed cancelled"
conclusion_ success "still running after the watch ended" "in_progress " "in_progress " "completed success"
conclusion_ success "lost requests" error error "in_progress " error "completed success"
conclusion_ fails "run that cannot be read" error

if [ "$failures" -gt 0 ]; then
  echo "$failures case(s) failed" >&2
  exit 1
fi
