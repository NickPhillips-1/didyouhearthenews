# Bias distribution

Left, Center, and Right percents come from the API. Untracked outlets are counted and left off the bar.

## Sub-features

- `bias-strip`: the story Coverage breakdown lists Left, Center, and Right counts with the API percents. The home lead keeps a compact bar with no labelled strip.
- `bias-empty`: when tracked total is 0, the compact bar is still present on the home lead and on Latest. Latest does not print a visible article line. The labelled strip is omitted. A tile does not print "No tracked sources" or "unrated". The story page says "No coverage labels yet." and still names Untracked.
- `bias-untracked`: untracked outlets stay out of the percent. The story coverage card names that count. Percents still sum from tracked only.

## How to get to it (user POV)

- Home: the lead shows a compact bar under the publication line. Latest rows show the compact bar and no visible article line. When nothing is tracked, the compact bar stays, with no percent labels and no "No tracked sources".
- Story page: Coverage breakdown sits beside the opening on a wide canvas. When articles are rated, it lists Left, Center, and Right with API percents. Coverage groups All, Left, Center, and Right sit above the photo and switch the comparison.

## Driving it with scripts/control-news-rater

Preconditions: a story whose `distribution.trackedTotal` is greater than 0. Fresh data has no such story. Stop and say so.

- Action: open that story from the lead link. Command: `scripts/control-news-rater click --name "Lead story:"`. Expect: `text` includes a percent, "Coverage breakdown", and the story title.
- Action: screenshot. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/bias-story.png`.
- The numeric contract is not proved by the screenshot. `mvn -q test` runs `BiasDistributionServiceTest` and `BiasDistributionProperties`.

## Gotchas

- Do not recompute percents in the page. The template check fails that.
- A story whose outlets are all untracked still shows the compact bar on home and on Latest. That is success for `bias-empty`. Do not print "No tracked sources" on a tile.
- Home hides labelled percents on the lead. The compact bar stays. The story Coverage breakdown is where the labelled counts appear.
- Clustered copies are not a separate distribution exclusion. `BiasDistributionService.compute` counts every article it is given.
