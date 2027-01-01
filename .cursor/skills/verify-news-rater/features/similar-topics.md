# Similar News Topics

The landing page lists Business, Technology, Economy, Politics, and Media under Similar News Topics.

## Sub-features

- `similar-topics-list`: the front page shows Similar News Topics and those five desks. When a pictured story or feed row matches a desk, that row shows the photo.
- `similar-topics-open`: the topic name opens `?topic=` for that desk.
- `similar-topics-guest-follow`: a guest plus opens signup.

## How to get to it (user POV)

- Open the site root.
- Similar News Topics sits under Latest News Stories, or to its right on a wide canvas.
- The topic name opens that desk. The plus follows it, or opens signup for a guest.

## Driving it with scripts/control-news-rater

The harness is not an automated markdown runner. Feature id `similar-topics`.

Preconditions: `up` and `doctor ok`.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `expect --text "Similar News Topics"`, `expect --text "Business"`, `expect --text "Technology"`, `expect --text "Economy"`, `expect --text "Politics"`, and `expect --text "Media"`.
- Action: capture the list. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/similar-topics.png`. When pictured coverage exists for a desk, that row shows the photo.
- Action: open Business. Command: `scripts/control-news-rater click --name "Business"`. Expect: the page is the Business desk.
- Action: return home and use the guest plus. Command: `goto /`, then `click --name "Follow Technology in Similar News Topics"`. Expect: `expect --text "Sign up"` or the signup form.

## Gotchas

- Guest Topics in the sidebar also lists these names. Prefer the Similar News Topics plus, whose accessible name includes "in Similar News Topics".
- The operator's app on port 4200 is a different database. Doctor must show a verification URL and a data directory under `artifacts/verify/instance`.
