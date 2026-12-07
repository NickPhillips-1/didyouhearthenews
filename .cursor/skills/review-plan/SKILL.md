---
name: review-plan
description: >-
  Spawn the interrogate-reviewers panel to review a plan, design, or proposal
  for Did you hear the news, then synthesize agreements, disagreements,
  blocking issues, and a verdict. Use when the user asks to review a plan,
  design, or proposal, or says /review-plan.
---

# Review a plan

Review the plan. Do not implement it, edit it, or open a PR. Do not run Bugbot or security-review. A branch diff or a pull request is outside this skill. Say so and stop.

The brand is "Did you hear the news". Packages stay `com.newsrater`. The briefing is the product.

## Input

The plan is the text the user pasted, a file path they named, or the design already in the conversation. No plan: stop and say so.

Read the whole plan. Restate the intent in your own words from the plan and the user's message. Ask once when the goal is unclear, then stop until the user answers. Do not summarize the plan away before the reviewers see it.

## Panel

Read `~/.cursor/rules/pstack-models.mdc` at spawn time. The panel is the `interrogate reviewers` line. One reviewer per entry. A repeated slug is two reviewers. `auto` or `inherit-parent` runs on the parent model: omit `model`.

If that line is missing, use the panel fallback `claude-fable-5-2-high`, `claude-opus-5-5-high-fast`, `gemini-4-neon-xhigh`, and say the line was missing.

Keep each listed level. Do not raise or lower it. If the Task tool rejects a slug, do not send that slug again. Strip a leading `cursor-`, then take the nearest listed slug in the same family. The family is the longest match of `claude-fable`, `claude`, and `gemini`. Any other family is the text before the first hyphen. If none fits, drop that reviewer and say so. The line length is the panel size. If a rejection leaves fewer than two reviewers and the line named two or more, stop.

## Spawn

Spawn every reviewer in one message. `subagent_type: generalPurpose`, `run_in_background: true`, local (do not set a cloud environment), no worktree. Pass `model` only for a real slug.

Same brief for every reviewer. Models differ. Do not assign lenses.

A file plan: pass the path. A chat-only plan: paste the full text into the prompt. Reviewers do not see this conversation. Number each copy (`Reviewer 3 of 3`) so identical models stay distinct.

End the turn after the spawn. Do not poll. When the results are in, synthesize. A reviewer that returns nothing is a dropout. Continue with the rest and name it. Do not respawn.

## Brief

Fill the brackets. Leave the rest identical, including the checklist.

```
You are reviewer [N] of [TOTAL] reviewing a plan for Did you hear the news. You cannot see the other reviewers. Read the plan below. Read AGENTS.md at the repo root. You may read files the plan names. Do not edit, commit, prototype, or start the app.

Intent to test: [one or two sentences]

Plan:
[full plan text, or: read this file and treat its contents as the plan: PATH]

Report only issues that quote a plan passage and name a concrete conflict in AGENTS.md or the current code. Leave out style, naming, and risks that need a future change this plan does not make. No issues is a valid result.

Check the plan against all of these:
- Finish line. A bug is reproduced on the parent, then the same check passes on the change. A feature names a verify-news-rater feature id and an evidence path under artifacts/verify/evidence/. Green CI is not that proof. A bot approval is not that proof.
- Where code goes. UI HTTP stays in StoryApiService (list, get, create, feed). Screens call StoryApiService only. Controllers do not call repositories. Java DTO records and frontend/src/app/models.ts change in the same commit. Create sequencing stays in StoryService.create.
- Product. The briefing is the product. Outlet lean is a demo catalog in the background. The surface is not a bias chart, a media-rating guide, or a fact checker. Do not add an LLM summarizer unless this plan's task asks. CLUSTERED stories come from the clustering job in docs/cluster.md.
- Proof the plan names. Story-create ordering is formal/tla via scripts/run-tla.sh. Bias percents are BiasDistributionServiceTest and BiasDistributionProperties. Untracked outlets stay off the bar. A failed fetch does not abort create. Home empty state is the home-list feature. Lean import does not write dim_outlet. Auto-assign does not merge different objects on the labeled set.

Return only this shape:
Reviewer: [N] ([model slug or parent])
Intent: [one sentence]
Issues:
- title: [short]
  passage: [quote]
  conflict: [rule or file]
  blocking: yes or no
Clear:
- [what the plan already gets right, a few lines]
Issues: none is allowed. Then still fill Intent and Clear.
```

## Synthesize

Confirm each issue before it stays. The quoted passage is in the plan. The cited rule or file exists and says what the reviewer claims. A bad citation goes to Dropped.

- **Agreements.** Two or more reviewers, one root cause. Merge them. Name every reviewer.
- **Disagreements.** One reviewer only, or reviewers that contradict. Keep a single-reviewer issue whose citation checked out. Quote the plan. Where they contradict, state both claims and which one the plan and `AGENTS.md` support. Do not average them.
- **Blocking.** `blocking: yes` and the citation checked out. Blocking means the plan as written would miss the finish line, put code in the wrong place, drift the DTO contract, move create sequencing into a component, make outlet lean the product, or add a summarizer the task did not ask for.
- **Dropped.** Per reviewer, the count and why (no citation, style, a risk this plan does not create, or a citation that did not match).

**Verdict**, one of these:

- **Proceed.** No blocking issue stayed.
- **Change the plan.** Blocking issues are specific edits. List each edit.
- **Rework.** A blocking issue changes the shape of the change, or reviewers disagree on what is being built and the plan text does not settle it.

Do not apply the edits.

## Reply

```markdown
## Intent
[restatement]

## Agreements
- [merged issue, reviewers, passage]

## Disagreements
- [both claims, the plan quote, which claim holds]

## Blocking
- [issue and the edit that clears it, or "none"]

## Dropped
- Reviewer N (model): [count], [why]

## Verdict
[Proceed | Change the plan | Rework]
[the action, in a few sentences]
```

Name dropouts. An empty Issues list from every reviewer is a valid **Proceed**. Say "no issues survived".
