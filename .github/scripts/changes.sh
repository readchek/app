#!/bin/bash
# Says which of CI's jobs a pull request needs, as `job=true` or `job=false`
# lines for $GITHUB_OUTPUT. Outside pull requests every job runs, and so it
# does when a pull request changes a file this doesn't know, such as anything
# that runs CI. It needs a checkout with fetch-depth 2, where HEAD is the pull
# request merged into its base and HEAD^1 is that base.
set -euo pipefail

ios=false web=false android=false
# A pull request into another branch runs everything too: pointing it at main
# later starts no new run, and what it was built on would go unchecked.
if [ "$GITHUB_EVENT_NAME" = pull_request ] && [ "$GITHUB_BASE_REF" = main ]; then
  # Both names of a renamed file count, since either side may have mattered.
  files=$(git diff --name-only --no-renames HEAD^1 HEAD)
else
  files=everything
fi
while IFS= read -r file; do
  case "$file" in
    apple/*) ios=true ;;
    web/*) web=true ;;
    android/*) android=true ;;
    docs/* | .claude/* | *.md | LICENSE | .github/assets/* | .github/CODEOWNERS) ;;
    *) ios=true web=true android=true ;;
  esac
done <<< "$files"

echo "ios=$ios"
echo "web=$web"
echo "web-browser=$web"
echo "android-tests=$android"
echo "android-build=$android"
