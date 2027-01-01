# Welcome dialog

A first-visit dialog on the front page when the lead story has a photo.

## Sub-features

- `welcome-absent`: a fresh database has no lead photo, so the dialog stays closed.
- `welcome-open`: when the lead has a photo and this browser has not dismissed the dialog, it shows "Read the briefing" and "I'm not interested".
- `welcome-dismissed`: "I'm not interested" closes it, and a reload stays on the briefing without the dialog.

## How to get to it (user POV)

- Open the site root.
- The dialog covers the front page only when the visible lead still has a photo and `news-rater.welcome-dismissed` is unset.
- The lead itself prints the headline first. The photo follows that claim.
- "Read the briefing", "I'm not interested", "Close", Escape, and the backdrop all dismiss it and leave the reader on the briefing.
- The wordmark in the dialog is text. The link named "Did you hear the news" stays in the sidebar.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok`. Fresh data has no stories.

- Action: open the front page. Command: `scripts/control-news-rater goto /`. Expect: `scripts/control-news-rater expect --text "No stories yet"` and `expect --text "Did you hear the news"`. `text` does not include "Read the briefing".
- Action: capture the closed front page. Command: `scripts/control-news-rater screenshot artifacts/verify/evidence/welcome-dialog-absent.png`.

`welcome-open` and `welcome-dismissed` need a lead photo. A fresh database has none. Report them as unmet. Do not seed through a hidden endpoint. Check them in the browser against a front page that already has a photo. Evidence: `artifacts/verify/evidence/welcome-dialog-open.png` and `artifacts/verify/evidence/welcome-dialog-dismissed.png`.

## Gotchas

- A broken lead photo closes the dialog and does not write `news-rater.welcome-dismissed`.
- The dialog is mounted from the front page only. Story, login, and signup do not show it.
- "Dismiss welcome" is the backdrop. "Close" is the control on the card.
- Several controls include the words "Did you hear the news". `click --name "Did you hear the news"` still matches the sidebar link, because the dialog wordmark is not a link.
