# Account onboarding

Sign up, choose three desks, finish, then log in again without the desk dialog.

## Sub-features

- `account-onboarding`: a fresh database creates `reader.account-onboarding@example.test`, chooses Technology, Economy, and Business, lands on the empty front page, and a later login does not reopen the desk step.

## How to get to it (user POV)

- Open Sign up.
- Enter Email and Password, then Sign up.
- The dialog asks for at least three desks. Choose three, Continue, then Start reading.
- Log out from the account page. Log in with the same email and password. The desk dialog stays closed. For you is the front page, not the account page.

## Driving it with scripts/control-news-rater

Preconditions: `up` and `doctor ok` on a fresh database. This email must not already exist. A fresh database has no stories, so the empty home does not prove that chosen desks lead For you. The home spec does.

- Action: open sign up. Command: `scripts/control-news-rater goto /signup`.
- Action: enter the reader. Command: `scripts/control-news-rater fill --name "Email" --text "reader.account-onboarding@example.test"` and `fill --name "Password" --text "NewsRater123!"`.
- Action: submit. Command: `scripts/control-news-rater click --name "Sign up"`. Expect: `expect --text "Choose at least 3 desks"`.
- Action: capture the choose step. Command: `aria` saved to `artifacts/verify/evidence/account-onboarding-choose-aria.txt` and `screenshot artifacts/verify/evidence/account-onboarding-choose.png`.
- Action: choose three desks. Command: `click --name "Choose Technology"`, `click --name "Choose Economy"`, `click --name "Choose Business"`.
- Action: continue. Command: `click --name "Continue"`. Expect: `expect --text "Your front page is ready"`.
- Action: capture the ready step. Command: `aria` saved to `artifacts/verify/evidence/account-onboarding-ready-aria.txt` and `screenshot artifacts/verify/evidence/account-onboarding-ready.png`.
- Action: start reading. Command: `click --name "Start reading"`. Expect: `expect --text "No stories yet"` and `expect --text "reader.account-onboarding"`. Expect-absent: `expect-absent --text "reader.account-onboarding@example.test"`.
- Action: capture the front page. Command: `text` saved to `artifacts/verify/evidence/account-onboarding-home.txt` and `screenshot artifacts/verify/evidence/account-onboarding-home.png`.
- Action: open the account page. Command: `click --name "Account"`. Expect: `expect --text "Log out"` and `expect --text "reader.account-onboarding@example.test"`.
- Action: log out from the account page. Command: `click --name "Log out"`. Expect: `expect --text "Log in"` and `expect --text "Get started"`. Screenshot `artifacts/verify/evidence/account-onboarding-logged-out.png`.
- Action: log in. Command: `goto /login`, fill the same Email and Password, `click --name "Log in"`. Expect: `expect --text "reader.account-onboarding"`, `expect --text "No stories yet"`, `expect-absent --text "Choose at least 3 desks"`, and `expect-absent --text "Log out"`.
- Action: capture the return. Command: `text` saved to `artifacts/verify/evidence/account-onboarding-after-login.txt` and `screenshot artifacts/verify/evidence/account-onboarding-after-login.png`.

## Gotchas

- A password input is not a textbox. `fill` finds Email and Password by exact label.
- Spring CORS allows local HTTP origins on any port. The verification proxy forwards `Origin` so signup from the UI port is not a 403. A CORS rejection is not `{ "message" }`, so the form would say "Something went wrong" if that allowlist is missing.
- `expect` waits until the copy appears. `expect-absent` uses that same timeout and fails if the copy is still there.
- The signed-in sidebar chip shows the email name and keeps the accessible name Account. It opens `/account`. The full email and Log out are on that page. The mobile tab is still labeled Account.
- Click Account before Log out. After login the reader lands on the front page, not the account page. Click Account, then Log out from the account page. Expect Log in and Get started after logout. `expect --text "reader.account-onboarding"` is the chip name on the front page. The login form already lacks the desk heading, so absence alone does not prove the front page loaded.
- A second signup of this email on the same database says "That email is already registered." `down` then `up` starts a fresh database.
