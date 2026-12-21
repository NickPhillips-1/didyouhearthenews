# Reader edition

The front page is a finite edition of events. The story page opens on what happened. Sources, the coverage curve, and outlet labels sit after that reading so a reader can move into the original reporting. Outlet lean is a demo catalog used to arrange coverage. It stays in the background.

If the code and this file disagree, change one of them in the same commit.

## Front page

`edition()` in `frontend/src/app/pages/home/front-page.ts` builds the page for the current desk, subtopic, search, and saved desks.

- Rank starts with the latest report or editorial change. If neither has a usable date, the briefing date is used. Future publisher dates are ignored.
- Reviewed notes can raise a story for a limited time: public impact, a primary record or reported finding, a recent update, and a grouped event with more than one publication. Extra articles, political labels, and clicks add nothing.
- On For you with no search, saved desks come first. Newer stories win ties.
- A title is used once, even when two story ids share that title.
- The edition is finite: at most three top stories, two uneven-coverage stories, and six desks of four. Extra matches stay off the home page, including topic pages. Search still uses `/api/stories/index`.
- Management "On the front page" is the same selection for a signed-out reader on For you with no search (`frontPageStoryIds`). Latest is a feed of articles and is not part of that set.

On For you with no search, Daily Briefing sits to the left of the top story. The card uses the first pictured edition stories, at most eight. It shows the lead photo, the story count, the article count, a read time of one minute per story, the lead headline, the attributed dek when one exists, and the next headlines. Each title opens that briefing. A clustered overview that starts with `Reports on` stays off the card. Top News Stories sits directly below that card, in the same column width. It lists the first pictured edition stories, at most five, as underlined headlines. Each row keeps a compact coverage bar and a caption from the API percents, with the publication count when one exists. Those listed stories stay out of the topic desks. On a wide canvas a vertical rule separates that left column from the top story. On a narrow canvas the left column stacks above the top story. Topic and search pages keep the current heading and do not show the card or the list.

The lead prints a large underlined headline and attributed dek first. The credited photo follows, with rounded corners and the credit on the image. A story or Latest row with no photo stays off the landing page. The lead is the first pictured edition story. On a wide screen the photo sits beside that copy. On a narrow screen it sits below. Publication count comes from `reading.publicationCount`. `articleCount` stays the public article total, including failed fetches and off-catalog headlines that the public bar already drops. A clustered overview that starts with `Reports on` is not a dek. Remaining edition stories sit in topic sections under a rule. Those desks sit side by side with unequal widths: the first desk is wider, the second is supporting, and a third desk is a narrow rail on a wide canvas. A vertical rule separates neighboring desks. On a medium canvas the first two desks share the row and a third desk wraps below. The featured desk opens on a large first story. The rail keeps the headlines on the left and small thumbnails on the right. A lone desk spans the row. A topic section keeps a compact coverage bar and drops the coverage caption.

A guest with a lead photo still gets the first-visit welcome dialog.

The landing page lists Similar News Topics: Business, Technology, Economy, and Media. Each row shows a photo from current coverage of that desk when one exists. The topic name opens that desk. A plus follows the desk for a signed-in reader, or opens signup for a guest. On a wide canvas that list sits to the right of Latest News Stories, separated by a vertical rule.

The landing page shows My News Bias for a signed-in reader. It names the reader, counts the stories they opened, and draws the combined Left / Center / Right bar from `POST /api/stories/distribution`. With no rated articles yet, the bar shows three `?` segments. See what you're reading opens `/reading`. Guests do not see the card. Opening a story records that id only while signed in.

## Latest

Latest News Stories lists at most eight feed rows from the last day. A row keeps the publisher, time when present, headline, and that outlet's coverage bar. The visible article line stays off the row. When the opened briefing or the feed has a photo, that rounded photo sits beside the headline. When the row's briefing is on the current list, the publication count is shown. A headline waiting for review stays in the list and does not open the candidate event. It still opens the briefing whose title is that headline, or is created, then opened.

## Story page

The story opens with the kicker Story briefing, the headline, and an attributed dek. The photo and coverage breakdown follow. Coverage breakdown lists publication count, rated articles, and Left, Center, and Right counts with the API percents. Untracked stays named beside that total. Coverage comparison (`How it’s being covered`) comes after that opening, with All, Left, Center, Right, and Untracked groups. Sources are a numbered list, with a primary record as its own row when a reviewed note supplies one. The article track follows.

Reviewed notes can add background, reported findings, allegations, open questions, coverage notes, corrections, and updates. Without those notes, the comparison quotes headlines or excerpts. No generative model writes the comparison.

Copy stays a briefing. The page does not use a fact-check voice.

## Optional reviewed notes

`news-rater.editorial.stories` is optional. The default configuration has none. Each entry is bound to one story id and must match that story's public title and the ordered visible article URLs. A new visible article, a title edit, or a reorder withholds the notes.

A note is published only when it has text, a source, and an HTTPS URL. Corrections and updates also need a date that is not in the future. A photo note needs an HTTPS image URL and alt text.

Publication counts use distinct names from available reports. Failed fetches, blank names, and `unknown` are skipped.

## Distribution

`BiasDistributionService.compute` counts every article passed in. `StoryService` passes the articles a reader still sees (`readerArticles`): off-catalog headlines stay off the public bar. Untracked articles stay outside the percent.

Clustered duplicate copies that never become public articles are not on the story. That is a publishing rule. It is not a separate exclusion inside the distribution. A copy that is among the public articles still counts. Two public articles from the same publication still count as two articles. Publication count is the distinct-name figure on `reading`.

## Limits

- Ranking bonuses from impact and evidence fire only when reviewed notes exist. With no `news-rater.editorial.stories`, rank is recency, saved desks on For you, then a short clustered breadth bonus.
- Notes bind to exact title and URL order. A silent mismatch withholds the edition notes.
- The edition cap can hide a matching story from home. Search can still find it by title.
- This edition does not add an LLM summarizer.
