# Bias distribution

Left, Center, and Right percents come from the API. Untracked outlets are counted and left off the bar.

## Sub-features

- `bias-strip`: labelled Left, Center, and Right percents on the tracked home lead and on the story page. Other home tiles do not show those labels.
- `bias-empty`: when tracked total is 0, the compact bar is still present: an empty track and "Untracked · N articles". The labelled strip is omitted. A tile does not print "No tracked sources" or "unrated".
- `bias-untracked`: untracked outlets stay out of the percent. The compact line names that count. Percents still sum from tracked only.

## How to get to it (user POV)

- Home: the tracked lead shows the labelled strip. Every story tile shows the compact bar. When nothing is tracked, the bar is an empty track and the line says Untracked, with no percent labels and no "No tracked sources".
- Story page: the coverage region and the overview radios Left, Center, and Right.

## Driving it with scripts/control-news-rater

Preconditions: a story whose `distribution.trackedTotal` is greater than 0. Fresh data has no such story. Stop and say so.

- Action: open that story from the lead link. Command: `scripts/control-news-rater click --name "Lead story:"`. Expect: `text` includes a percent and the story title.
- Action: screenshot. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/bias-story.png`.
- The numeric contract is not proved by the screenshot. `mvn -q test` runs `BiasDistributionServiceTest` and `BiasDistributionProperties`.

## Gotchas

- Do not recompute percents in the page. The template check fails that.
- A story whose outlets are all untracked still shows the compact bar and an Untracked line. That is success for `bias-empty`. Do not print "No tracked sources" on a tile.
- Home hides the labelled lead curve when tracked total is 0. The compact bar stays. The tracked lead is the only labelled curve on the home page.
