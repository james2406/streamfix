# GitHub Issues

Use `gh` in this checkout for issues and specs. Before the first issue creation each session, run `gh repo view --json nameWithOwner`. If the target differs from `james2406/streamfix`, confirm with the user before filing.

## Issue operations

- Publish with `gh issue create --title "..." --body-file -`. Pass the body on stdin.
- Fetch with `gh issue view N --json number,title,body,labels,comments`.
- List with `gh issue list --state open`. Filter with `--label` as needed.
- Change labels with `gh issue edit N --add-label NAME` or `--remove-label NAME`.
- Explain the resolution with `gh issue comment N --body "..."` before running `gh issue close N`.

**PRs as a request surface: no.**

## Relationships

Use `gh api --method POST` with the paths below. Replace N with the child or blocker's issue number in `gh api repos/james2406/streamfix/issues/N --jq .id` to obtain its numeric database ID.

- Link a child with `repos/james2406/streamfix/issues/PARENT/sub_issues -F sub_issue_id=CHILD_ID`. If unavailable, start the child body with `Part of #PARENT`.
- Add a blocker with `repos/james2406/streamfix/issues/CHILD/dependencies/blocked_by -F issue_id=BLOCKER_ID`. If unavailable, use `Blocked by: #N` in the child body. Work can start when all blockers are closed.

## Wayfinding operations

Use one `wayfinder:map` issue with child tickets labelled `wayfinder:<type>`. Keep a task list on the map if sub-issues are unavailable. Claim the first open, unassigned, unblocked child in map order with `gh issue edit N --add-assignee @me`. Comment with the answer, close the ticket and add a summary and link to the map’s Decisions-so-far.
