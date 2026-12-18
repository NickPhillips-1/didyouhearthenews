# Management

`/management` is the administrator monitor for ingest, clustering, and the bias bar. The page stays outside the reader shell. An administrator sees Management in the reader sidebar. A guest and a reader do not.

## Sub-features

- `management`: an administrator on a fresh database sees Overview, a separate Review section, Clustering and Bias distribution as dropdowns, zero counts, "Clustering is off.", "Bias distribution is off.", and "Insufficient evaluation data".

## How to get to it (user POV)

- Open `/management` while signed out. The login page opens.
- Sign up as `admin@example.test`.
- The sidebar separates Review, Clustering, and Bias distribution. Review is the Review queue. Clustering and Bias distribution are dropdowns of management pages, not headlines. Clustering opens Activity logs. Bias distribution opens Source registry.
- Clustering is off. Bias distribution is off, because it is calculated when clustering publishes a story. Accuracy says "Insufficient evaluation data".
- The reader sidebar shows Management for this administrator.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Verify lists `admin@example.test` and leaves cluster and management writes off.

- Action: open management signed out. Command: `scripts/control-news-rater goto /management`. Expect: `expect --text "Log in"`.
- Action: sign up. Command: `goto /signup`, fill Email `admin@example.test`, fill Password `NewsRater123!`, click "Sign up". The return path is `/management` only when login was opened from that page. After a direct signup, open `/management`.
- Action: read the monitor. Command: `scripts/control-news-rater goto /management`. Expect: `expect --text "Overview"` and `expect --text "Review queue"` and `expect --text "Clustering is off."` and `expect --text "Bias distribution is off."` and `expect --text "Insufficient evaluation data"` and `expect --text "Did you hear the news"`.
- Action: open the clustering dropdown. Command: `scripts/control-news-rater click --name "Show clustering"`. Expect: `expect --text "Activity logs"`.
- Action: open the bias dropdown. Command: `scripts/control-news-rater click --name "Show bias distribution"`. Expect: `expect --text "Source registry"`.
- Action: capture the separated sidebar. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-sidebar-groups.png`.
- Action: leave the desk step so the rail is usable. Command: `scripts/control-news-rater goto /`, then `click --name "Skip for now"`, then `click --name "Start reading"`. Expect: `expect --text "Management"` and `expect-absent --text "Choose at least 3 desks"`.
- Action: capture the rail. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-sidebar.png`.
- Action: open the monitor from the rail. Command: `scripts/control-news-rater click --name "Management"`. Expect: `expect --text "Overview"` and `expect --text "Clustering is off."` and `expect --text "Bias distribution is off."`.
- Action: capture the page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/management-empty.png`.

## Gotchas

- Live precision, recall, and F1 stay "Insufficient evaluation data". The checked-in fixture is not a production score.
- Cosine is hashing-v1 and is not the assign cutoff.
- Production changes are off. The page says so.
- The page does not run clustering or embed a headline when it opens.
