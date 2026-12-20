# Changelog

All notable changes to AuraSpend are recorded here.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and
the project follows [Semantic Versioning](https://semver.org/spec/v2.0.0.html)
from 0.1.0 onward — though note that below 1.0.0 the leading digit carries no
compatibility promise, so minor versions may contain breaking changes to
internal APIs.

## [Unreleased]

### Added

- **State survives process death** — the Activity list filter (search query,
  type/category chips, month, sort), the SMS review screen's manual-entry
  draft and the budget add sheet's half-built form are now written to a
  `SavedStateHandle` scoped to the navigation entry, so switching back to the
  app after the system reclaimed it restores exactly what was on screen. The
  Analytics period picker uses `rememberSaveable` for the same reason.
- **Encrypted Drive backup** — every new backup to Google Drive is now wrapped
  in a password-derived envelope (PBKDF2-HMAC-SHA256, 600k iterations, AES-GCM)
  before upload. The password is typed at backup and at restore and is never
  stored; a forgotten password means the backup cannot be opened, which the
  dialog states up front. Backups made before this change are plain JSON and
  still restore without a password — restore detects the envelope and prompts
  only when it must. The privacy page's "not encrypted" disclosures are
  updated to match.

## [0.1.99] — 2026-11-06

### Added

- **App shortcuts.** Long-press the AuraSpend icon for Quick Add, Activity and Review SMS. Each one opens the thing it names, including when the app is already running.
- **A written reason for the SMS permission.** Before Android's prompt, the app now says what it reads (transactional bank, card and UPI messages), what it ignores (OTPs and personal messages) and that parsing stays on the device — in English and Hindi.

### Changed

- **The transaction detail screen now runs on a ViewModel.** State, lookups and saving moved out of the composable into `TransactionDetailViewModel`, with a 214-line test suite behind it. No schema or data-model change: the same screen, with a testable spine.

### Site

- The header's moon/sun icon button is replaced by an MIT-licensed day/night switch, adapted to the site's palette.
- Two comparison pages are published: expense trackers in India, and offline expense trackers for Android.

## [0.1.98] — 2026-11-04

A presentation release, and a subtraction rather than an addition. **No schema,
data-model, corpus or classification change** — the 82-case golden corpus is
bit-identical (80/82 exact, 97.6 %, type 98.8 %, category 100 %, merchant
98.8 %, amount 98.8 %).

### Changed

- **Page navigation is instant.** There is no slide, no fade and no zoom
  between screens: the destination is there in the frame after the tap.
  Tab switches had been instant since 0.1.91; every other destination still
  moved, and the motion was doing damage. A push slid the new page in by an
  eighth of the screen over 200 ms while the outgoing page faded out in 100 ms,
  so the last half of the move played over empty background. Back was worse: it
  nudged the page an eighth of the width and then removed it mid-screen, which
  read as a nudge followed by a blink. Measured on a Moto G40 at 60 fps, a push
  held 18 frames of motion over 166 ms and a Back 17 frames over 223 ms; both
  are now one frame, and the only motion left around a tap is the touch ripple.
  One fewer full-screen layer to composite is also the cheapest option on the
  mid-range phones this app targets.

### Fixed (site)

- **The privacy and terms pages are generated from one source** rather than
  hand-written twice, and the generated privacy policy gains the
  "Permissions, and why each is needed" section the hand-written page never
  had.
- **`tools/stamp_site_chrome.py` works again.** It was a silent no-op — it
  looked for placeholders that had been filled in by hand years earlier — so
  "re-run it after changing the chrome" was untrue.

## [0.1.97] — 2026-10-22

Patch on 0.1.96. **No schema, data-model or corpus change** — the 82-case
golden corpus is bit-identical (80/82 exact, 97.6 %, type 98.8 %, category
100 %, merchant 98.8 %, amount 98.8 %, date 17/17).

But a real export exposed **five families of silent wrong rows**. They were
invisible to the corpus because the corpus is bank shapes and these are all
counterparty and statement shapes. Nothing in this release changes what the
app already recorded; it changes what it stops recording wrong from now on.

### Fixed

- **A bank's balance could be booked as the transaction amount.** One bank
  writes the movement bare and the balance rupee-marked, so the balance was the
  only rupee figure in the body and the picker chose it — often on top of the
  same deposit, recorded correctly from another message. Balance clauses are
  now masked before amounts are collected, and a bare figure next to its verb
  is read when nothing rupee-marked is left.
- **A statement summary could be booked as one movement.** A numbered list of
  legs ("1) … Cr 2) … Dr") closes with a balance, and the balance became the
  amount. A numbered leg list is now a hard veto: a single movement never
  numbers its legs.
- **A counterparty's receipt could be booked as your income.** A utility, an
  insurer, a lender and a courier each write "your payment has been received"
  or "payment update", and every one carries a credit word. Five measured
  signatures now veto it — and the counter-case is pinned: a payment
  confirmation that is your **only** record of a real expense still books.
- **Both legs of your own transfer could be booked as spending.** One message
  can describe a debit from one of your accounts and the credit into another.
  That is now a transfer, which the totals exclude.
- **A "valid until" clause could put a transaction in the future.** A stated
  date more than a day after the message arrived now falls back to the
  arrival.
- **Fragments reached the merchant column** — a clause cut mid-account, a
  bare honorific, a bare number, a button label. Cleaning now happens in one
  place, and **both** the parser and the on-device model go through it.
- **Real merchants were filed as Transfer**, which removed them from every
  spending total. Twelve families are now categorised: hospitals and
  pharmacies whose names are abbreviated, fuel stations in the plural, a
  supermarket that resolved two ways by spelling, a gold savings scheme,
  restaurants, bakeries, sweets and a supermarket chain.

### Note

**This release is forward-only.** Transactions already in your database keep
the amounts, dates and categories they were given. A re-ingest is the only
way to correct history, and that is your call, not the app's.

## [0.1.96] — 2026-10-21

Patch on 0.1.95. **No schema, data-model or classification-accuracy change** —
the 82-case golden corpus is bit-identical (80/82 exact, 97.6 %, date 17/17).

### Fixed

- **A transaction could be dated with the day its inbox was scanned instead of
  the day its message arrived.** `detectDateTime` read the word "today"
  anywhere in a body as a date and answered with the wall clock, which made the
  arrival-time fallback added in 0036 unreachable. Advertising copy that said
  "…the match Today!" booked a 2021 message on the day of a re-scan, years
  later. The branch is gone: a message that states no date now inherits its
  arrival time.
- **Parsing no longer depends on the wall clock**, so the same message cannot
  parse to a different date on a different day.

### Changed

- A body that says "yesterday" now gets the arrival day rather than arrival − 1.
  One day, rare — against an error measured in years. If it is wanted back, the
  place is `toTransaction`, which holds the anchor.

## [0.1.95] — 2026-10-21

Patch on 0.1.94. **No schema, data-model or corpus change** — the 82-case
golden corpus scores exactly what it scored before (80/82 exact, 97.6 %), which
is the point: the marketing this release refuses was never in it. Two UI
defects are fixed, and roughly two dozen marketing shapes stopped being saved as
money.

### Fixed

- **Home's "see all" opened Activity with `{query}` written into the search
  box.** The route constant was the destination *pattern*
  (`activity?categoryId={categoryId}&query={query}`), and navigating to it hands
  Navigation those placeholders as literal argument values — so the list was
  filtered to `{query}` and showed nothing. The template is now private to the
  graph and the navigable route is bare.
- **The Activity tab could never draw itself as selected.** The same two strings
  in reverse: the bar compared `NavDestination.route` (always the pattern) with
  the bare route. A top-level destination now carries both — the pattern for
  selection, the bare route for navigation.
- **Advertisements are no longer booked as money.** A message that quotes a
  price and a link, with no movement verb at all, is not a payment; and neither
  is a cashback offer, a coupon or voucher, a prize pool or a "welcome bonus
  that can be credited", a "shop and earn" instruction, a flat discount, a
  recharge confirmation's "pack credited", or a wallet credit that wants a
  click. A cashback that **has been credited** still is one, and a message that
  names money actually leaving is still a purchase.
- **A card instrument is not a debit.** "SBI Debit Card" contains the parser's
  debit word, so every card-marketing SMS silenced the informational vetoes and
  read as a purchase; the guard now evaluates with the instrument masked out.
- **An amount can contain a dot.** The veto windows stopped at `.`, so
  `Rs.1,499.00` cut a "get … cashback" phrase in half and the rule never fired.

### Changed

- **AGENTS.md gains hard requirement 11:** never record personal information in
  this repository — no names, numbers, accounts, senders or message text, and no
  screenshot of a real inbox — in docs, handoffs, tests, fixtures, commit
  messages or the site. Describe the shape; invent the example.

## [0.1.94] — 2026-10-21

Patch on 0.1.93. **No schema migration, no data-model change and no
classification change** — but this is not a presentation release either: the
Play build's update check now has somewhere to speak, and something new can
reach the user without the app being open.

### Added

- **The update check is quiet and visible at once.** One silent check — at most
  once a day, and it never starts anything on its own — feeds four surfaces: a
  line in Settings → About that says a newer version exists before you tap it, a
  small dot on the header avatar, one dismissible strip below the balance on
  Home, and the restart offer for a finished download. Which of them speaks, in
  what order, and when to stay silent is a pure function (`UpdatePolicy`) with
  seventeen tests, because five surfaces over one check is exactly how a
  helpful feature becomes the thing people turn off.
- **A finished download is no longer invisible.** Play's install status is read
  on every resume, so a flexible download that completed while the app was
  closed offers its restart the next time AuraSpend opens instead of waiting to
  be found in Settings.
- **A release can be marked urgent.** The upload now passes Play's
  `inAppUpdatePriority` (repository variable `PLAY_UPDATE_PRIORITY`, 0 by
  default). At priority 4 or 5 — and only when Play also permits the immediate
  type — the app opens Play's own full-screen update flow on launch rather than
  the strip. A routine release never interrupts.
- **A daily background check, with its own notification channel.** For someone
  who has not opened the app, an update waiting three days or more produces one
  notification, announced once per release. It has a separate channel
  (`app_updates`), so silencing updates does not silence classification, and it
  is never sent for a release that would open the blocking flow.

### Fixed (site)

- **The FAQ's expand chevrons were clipped by 3 px.** The rotation paints a
  longer diagonal than the box it turns in.
- **Footer links had 19 px tap targets**; they now clear 24 px without changing
  the footer's rhythm.
- **A wrong address now serves a real 404 page**, in the site's own layout,
  rather than GitHub's default.

### Changed (site)

- The download and privacy pages describe the new update behaviour, including
  that the check asks the Play Store already on the device and reaches no
  AuraSpend server — there is none.

## [0.1.93] — 2026-10-21

Patch on 0.1.92. **No data, schema or classification change** — but it is not
"presentation only" either, because one thing behaves differently now: a
settings row toggles when its title is tapped, which is what every other row in
that screen already did.

### Fixed

- **The Activity search field had no accessible name.** The hint was a `Text`
  sibling of the `BasicTextField`, inside a row with `.clickable` — and a
  clickable merges its descendants, so the merged node took its *text* from the
  field, which is empty. A screen reader announced a text field and not what it
  was for. The Quick Add merchant field had the same shape.
- **The Settings switches had no accessible name.** A `Switch` with no
  description, on a row whose title and subtitle are siblings of it rather than
  its label: "switch, off", and nothing after it. Four switches are affected,
  plus the recurring switch in the transaction editor.
- **Tapping a settings row's title did nothing.** Only the switch itself
  toggled the lock. The row now toggles, and the switch still consumes its own
  touches, so it cannot toggle twice.

### Added

- **An end-to-end UI suite** — thirteen Maestro flows, run by
  `tools/run_maestro.sh`. It found the three defects above in its first hour,
  and it is now the regression test for them.

## [0.1.92] — 2026-10-20

The second patch of the 0.1.9 line, following the project's own numbering
(`0.1.71` and `0.1.91` were the first patches of theirs). Unlike 0.1.91 this
one **does** carry a schema migration and two features — the schema change is
additive (two nullable columns, v9) and the migration is exercised by the
suite — so the changelog says so rather than repeating "presentation only".

### Added

- **The home screen, rebuilt.** The Aurora composition in the Quiet Ledger's
  language: the hero as a flat tonal block with the month's in and out split by
  a hairline, a seven-day cash-flow area chart, the budgets as a carousel of
  rings, the subscriptions, the accounts, and today's rows. The gradient stays
  retired.
- **Accounts and cards as a ledger.** When a bank message states a balance, the
  app now keeps it: one row per account or card, with the last four digits and
  when the figure was last seen. The hero says "Available" instead of the
  month's flow once there is one.
- **A fresh install reads the inbox at once.** The start-up pass runs on launch
  instead of waiting for the periodic worker, which could be six hours away —
  a tester's fresh setup sat at zero transactions until a restart kicked it.
- **A classifier may not invent a transfer.** The on-device model was allowed
  to assign the transfer category, which moved real spending out of the
  budgets; transfers are rule-decided now.

### Fixed

- **Rupee amounts with paise were mis-stated.** The Indian grouping path
  formatted with a one-decimal pattern and padded the second digit with a
  zero, so ₹123,456.78 rendered as ₹1,23,456.80 and ₹1.05 as ₹1.10. The demo
  data had no paise anywhere, which is why it went unnoticed until the app had
  a balance to show.
- **The Activity header described a different set of rows from the list under
  it.** It showed the month's unfiltered total, so a list filtered to one
  category or one direction sat under a number describing other rows — and an
  empty filtered list sat under a large one. It now counts what the list shows
  and names the scope.
- **A sender-routed bank's messages never carried a balance.** The global
  engine read the balance, but a per-bank parser returns its own result and
  bypassed it, so exactly the messages that state a balance were the ones that
  never got one. The figures are lifted where every parse converges.
- **Payee extraction.** A semicolon ends a payee name, a rejected candidate no
  longer hides a later one, a counterparty clause is not a merchant, and a
  written date is not a merchant. The rules were measured against a second
  parser over one message corpus.
- **Category gaps.** Travel portals and retail chains the app left blank are
  filed now.

## [0.1.91] — 2026-10-19

A patch on 0.1.9. **No data, schema or classification change** — presentation
only.

### Fixed

- **Plan said "0 active subscriptions" above a Subscriptions screen listing
  four.** The hub read only the tracked rows while that screen also shows the
  recurring payments the classifier detected, so anything detected but not yet
  tracked was invisible to the count. It now reads both and reads
  "N active · M detected". Suggestions still stay out of the monthly total until
  they are tracked.

### Added

- **Home shows the last seven days** as a strip of columns — the same component
  Insights uses, today's column in ink. Below the budgets card, a day with no
  transactions used to leave the screen empty.

### Changed

- **Tab switches are instant.** A cross-fade put each of two full screens into
  its own alpha layer for the animation; the worst tab frame was 17.4 ms against
  a 16.7 ms budget. Pushed screens keep a 200 ms slide.

## [0.1.9] — 2026-10-18

A **release-only crash fix**. 0.1.8 aborted the moment the on-device categoriser
ran, which is to say the moment a bank message was classified. Nothing changed in
what the app does, only in what R8 is allowed to remove.

### Fixed

- **The production build crashed while categorising a message.** R8 had stripped
  `ai.onnxruntime.TensorInfo` and `OnnxJavaType`; the runtime's JNI constructs
  them by literal name (`FindClass("ai/onnxruntime/TensorInfo")` plus a
  `GetMethodID` whose signature names `OnnxJavaType`), so the lookup returned
  null and the VM aborted:

  ```
  JNI DETECTED ERROR IN APPLICATION: java_class == null
      in call to GetMethodID
      from boolean[] ai.onnxruntime.OrtSession.run(...)
    #06 convertToTensorInfo
  ```

  A JNI abort cannot be caught by the `try/catch` around the classifier, so the
  whole app died — and `Log.w("On-device categorisation crashed…")` never
  printed. Debug builds are not minified, which is why every on-device check so
  far passed: **the encoder had never run in a minified build.** Fixed with a
  keep rule for the package.

### Changed

- `tools/verify_r8_release.sh` now derives the classes the JNI needs **from the
  shipped `libonnxruntime4j_jni.so`** instead of a hand-written list of three.
  The old check looked only at the classes `JNI_OnLoad` resolves, which is a
  different set from the ones the runtime constructs while running inference.

## [0.1.8] — 2026-10-18

The **Quiet Ledger** interface: the app redrawn on the interface concept
(handoffs 0057–0062). Monochrome chrome with colour only in the data, a
typographic hero instead of the gradient, bars instead of rings and donuts, and
a first-run that speaks the same language. **No data, schema or classification
change** — the SMS pipeline, the money arithmetic and the stored data are
untouched.

### Changed

- **A new look, app-wide.** The old purple Aurora brand is gone: warm paper and
  ink with a single violet accent, red demoted to a status colour, and Plus
  Jakarta Sans carrying the hierarchy at its real weights (every 700 had been
  rendering at regular weight — one variable font registered six times).
- **Home is a glance, not a dashboard.** Balance, a flow bar, a "needs you" rail
  (an over-budget sentence or the review queue), one budget aggregate, recent
  activity and cash flow. The spending chart moved to Insights as a daily strip.
- **Activity** gained a month + total sub-line, one filter row on the app's
  standard chip, and row metadata that is the time of day — the sticky header
  already names the day. **Insights** ranks categories and merchants, capped at
  six rows with a summed tail.
- **Plan** states how far over you are and on what; over-budget rows show the
  true percentage instead of clamping at 100 %.
- **Settings** regrouped into Money / Messages / Appearance / Data / About, with
  the theme behind a sheet and a live review-queue count.
- **First-run** redrawn to match (handoff 0062): a tonal disc instead of a violet
  gradient medallion, the concept's ink button, and Skip as the one violet link.
- **Quick Add** follows the concept's order and opens expanded, so Save is never
  below the fold. One `AuraChip` control is now shared by Activity, Quick Add,
  the editor, classification, budgets and subscriptions.
- **Default category colours** retuned to the concept's palette (new installs and
  the category picker; existing rows keep whatever the user chose).
- **Money's minus sign** is one glyph (U+2212) in every locale, instead of the
  platform's hyphen in the non-Indian grouping path.

### Fixed

- **Screen transitions no longer rebuild the app.** `AuraAppChrome` called
  `content()` from three branches, so every top-level ↔ detail crossing moved the
  whole `NavHost` subtree in the composition; it is one stable slot now. Home's
  `LaunchedEffect(Unit)` also re-ran its whole load on every return, cancelling a
  live Room subscription to re-run four aggregate queries.
- **A fresh baseline profile** (the old one knew none of the current screens).
  Worst UI-thread frame on Activity → detail → back, release build: 66 ms → 33 ms
  with the new profile in place.

## [0.1.71] — 2026-10-17

A UI-correctness patch from a full on-device walk (handoff 0056). No database,
data-model or classification change.

### Fixed

- **Quick Add's category picker** now uses the app's standard chip — an M3
  `FilterChip` with the category avatar inline, the same control as the
  Activity filter row and the transaction editor. The tile it replaces had
  labels overflowing a fixed 96 dp pill and an invisible selected state.
- **Budget percentages no longer clamp at 100 %.** The Plan hub said "100 %
  used" next to ₹33,467 of ₹26,000, with a purple ring; it now reads **128 %**
  with an error-coloured ring and **"Over by ₹7,467"**. Both budget rings show
  the true number too.
- **The Insights saving badge** takes its minus from the shared money helper
  (U+2212) instead of the platform hyphen, matching the net amount beside it.
- **The Plan hub scrolls** at very large font scales instead of clipping its
  last rows; the header stays pinned.
- Home's budget chip announces the true percent to screen readers.

## [0.1.7] — 2026-10-17

A Play-distribution release. No database, data-model or classification change.

### Added

- **Play-only in-app updates.** Settings → About now has **Check for updates**
  in the Play build. It asks Play whether an update is available, starts a
  flexible download, and turns into **Update ready — tap to restart** when the
  download finishes. There is no forced update and no update prompt on launch.
- The F-Droid build has no Play Core dependency and no update row; F-Droid
  handles updates there (ADR 0013). The dev build also hides the row.


## [0.1.6] — 2026-10-17

A classification-correctness release, prompted by a closed tester's export
(handoffs 0047 and 0050). No visual redesign, no new feature, no schema change,
and no change to the encrypted database — existing rows carry over unchanged.

### Changed

- **Classification accuracy re-measured honestly** — the golden corpus now
  scores amount and date and counts correct rejections as passes. Measured:
  **80/82 exact (97.6 %), type 98.8 %, category 100 %, merchant 98.8 %,
  amount 98.8 %, date 100 %**. The one accepted false veto is the documented
  Canara phishing trade-off.

### Fixed

- **Informational messages are no longer saved as transactions.** Reward and
  loyalty points, mutual-fund NAV notices, card offers and expiry reminders all
  carried an amount plus a word the movement lexicon knows ("points have been
  credited"), so the amount+verb rescue kept them — several were booked as
  income. They are vetoed now, with the load-bearing rule that **a completed
  debit outranks every informational phrase**: a purchase that merely earns
  points or mentions an offer stays a purchase.
- **Payment rails are not categories.** `upi`, `neft`, `imps`, `rtgs` and
  `transfer` were category cues, which filed 43 % of a closed tester's export
  under "Transfer" — including payments to shops whose category was perfectly
  readable. A rail decides nothing by itself now; a rail with a person-shaped
  counterparty is a person-to-person transfer, where **money received is income
  and money sent is an expense**.
- **Mutual-fund and SIP debits are investments**, and a fund's NAV can no longer
  become the merchant.
- **Payee names survive the compact "Refno" form** (as well as RRN and UTR),
  which used to leave a digit run that was rejected as an account-number
  fragment — taking the counterparty with it.
- **HDFC's "If not you" tail no longer drops a genuine debit.** The alert filter
  now takes the sender into account; unknown senders keep the hard phishing veto.
- **Sender routing merges over the global parse.** A per-bank parser can no
  longer blank a merchant or date the global parser already resolved (single-line
  Axis, Canara NEFT).
- **Own-account transfers are excluded from every total.** A transfer no longer
  inflates spending or income, and "transfer to self" is not booked as a purchase.
- **Batched debit/credit SMS book the primary movement** instead of dropping the
  whole message.
- **Merchant extraction:** names with digits, masked accounts, salary NEFT,
  refunds, autopay and subscription services are handled; junk clauses are
  rejected.
- **Category policy:** income is resolved separately from expenses, streaming
  services agree across both maps, insurance premiums recur, and manual triage
  uses the same resolver as the background pipeline.
- **Corrections teach future messages.** Detail-screen edits learn, memory
  generalises location suffixes, and a remembered category no longer suppresses
  recurring detection.
- **Broader SMS ingest** — rupee-only, ledger and sender-based markers. Foreign
  currency is no longer booked as rupees; it is surfaced as unrecognized until
  per-transaction currency exists.

### Notes

- No database migration. The encrypted database and every existing row are
  untouched.
- The terracotta UI work (handoff 0048) is **not** part of this release.

## [0.1.5] — 2026-10-15

A privacy release: the top two items of the improvement list, as separate PRs
that landed together.

### Added

- **App lock** (Settings → Security): an opt-in 4-digit PIN, stored only as a
  salted PBKDF2-HMAC-SHA256 hash, with a biometric shortcut where the hardware
  supports it. It locks on every cold start and again after more than a minute
  in the background — within that grace window (share sheet, file picker,
  Drive sign-in) the session stays unlocked. "Forgot PIN" wipes through the
  same sweep as Settings → Delete all data; there is no back door.
- **The database is encrypted at rest** (SQLCipher Community Edition,
  BSD-3-Clause). The passphrase is derived from a non-exportable Android
  Keystore HMAC key and never stored anywhere; an existing database is upgraded
  in place, once, before Room opens it.

### Notes

- The one-time upgrade is crash-safe: the plaintext original is moved aside
  rather than deleted, the encrypted copy takes its place, and only then is the
  backup removed. An interrupted upgrade restores the original and fails
  loudly instead of starting with an empty database.
- **Do not sideload an older release over 0.1.5** — a pre-0.1.5 build cannot
  open the encrypted database. Play prevents this for normal installs.
- Drive backup payloads and CSV exports are unchanged and remain unencrypted,
  as the app's own copy discloses.

## [0.1.4] — 2026-10-14

A correctness release measured against a real inbox: the on-device classifier
runs for the first time, the reconstructed books match message for message,
and the app gains its F-Droid build.

### Added

- **Detected subscriptions** — recurring payments the classifier had always
  flagged now surface under a "Detected from your messages" section, each with
  a one-tap Track that opens the add sheet prefilled. Suggestions stay out of
  the monthly total until confirmed.
- **Skipped-message history** in Smart Add — "Skipped (N)", Classify again and
  Skip all — so a parser fix can reach messages that were set aside.
- **Activity browsing**: month navigation, a newest/oldest sort toggle, and
  drill-down from Insights into the filtered list.
- **Settings**: SMS-access status, a categorisation-notifications toggle, and
  Delete all data (wipe, re-seed, re-scan).
- **Category icon and colour pickers** in the category editor.
- **Transaction detail**: tap the hero to re-categorize, Share as plain text,
  and the original SMS with sender and received time.
- **Investments category** — EPF contribution confirmations book as an
  investment, not income.
- **F-Droid build** — a third flavor without Google Play Services (and without
  Drive backup, which F-Droid's inclusion policy excludes; ADR 0012).

### Fixed

- **The optional on-device classifier now actually runs.** A wrong tokenizer
  filename and a missing model input had kept it inert behind caught
  exceptions while the UI said "ready".
- **Dates**: month-first formats ("Jul 22 2026") parse, and messages without a
  date are booked at their arrival time instead of when they were scanned.
- **Smart Add no longer lags** while a drain is classifying messages.
- **Fewer wrongly skipped payments** — the duplicate guard is paise-flat, and
  payments it had swallowed are restored on the next pass.
- **Dark and AMOLED visibility**: back buttons, month chevrons and the
  navigation-bar icons were black on every background; the theme now supplies
  the scheme's content colour.
- **The homepage chart** shows the last 7 days instead of a calendar week that
  read empty every Monday.
- The Skipped section stays visible even with no categoriser model installed.

### Changed

- Releases publish to Google Play (closed testing) in the same tag run that
  publishes the GitHub release.

## [0.1.3] — 2026-10-13

A categorisation fix release, measured by draining a real 1,952-message inbox
on a device: the triage surface became visible, and four defects that had
silently dropped or mis-filed real money are fixed.

### Added

- **Visible categorisation status.** The triage tab shows a determinate progress
  header, an "N messages waiting" line and a "Categorizing…" chip on the
  message being processed. A message being worked on is claimed before the
  expensive work, and a pass that dies mid-message is swept back into the
  queue on the next pass — instead of leaving a row stuck forever.
- **One honest notification per drain** — a single ongoing determinate
  notification while messages are categorised, and one summary at the end; the
  per-run "N transactions saved" posts are gone. Draining also continues in
  the background after the app is swiped away.
- OTPs, alerts and promos are dropped when messages are ingested, so the
  queue, its progress count and the pick-list hold only real candidates.

### Fixed

- **Genuine ICICI card spends were silently deleted.** ICICI appends
  "If not you, call 1800 2662/SMS BLOCK …" to every card alert, and the hard
  anti-fraud veto treated that tail as a phishing lure — three real spends
  appeared nowhere, not even in the unrecognised list. The veto now has one
  narrow exception for the bank's own alarm shape; phishing framings
  ("if not done by you", "not authorised by you") stay vetoed.
- **The triage screen no longer hides behind the optional 22 MB model.** The
  queue, its progress and its swipe actions render whether or not the model is
  downloaded; the model prompt now appears only when the queue is empty.
- **Credits phrased around their reversal were skipped as typeless.**
  "…is credited … as a reversal of debit transaction" and "…received …
  through Bharat Bill Payment System" made the debit and credit lexicons both
  fire; these now record as income, as do the card-payment acknowledgements
  they carry.
- **Dashed month-name dates ("21-JUL-26") never parsed**, so those
  transactions were saved with the time they were processed and one payment
  was false-skipped as a duplicate of an unrelated credit hours earlier. The
  date pattern, month-name matching and the duplicate check's amount gate are
  all fixed; saved transactions carry their real dates again.
- **"Payment attempt … unsuccessful" and "refund … has been initiated"
  notices** are treated as alerts instead of piling into the unrecognised
  list — money has not moved in either case.

**Verified on a device:** the full inbox drains to exactly the predicted
candidate set (706 rows, 0 failures, no duplicates), notifications match the
new model, and the test suite grew 382 → 396.

## [0.1.2] — 2026-10-11

The reliability release. A 32-finding code review is fixed end to end — the
on-device categoriser had been silently inert in production, and three separate
paths could lose, hide or overwrite real money — plus Google Drive backup,
a currency picker, and guarded release signing.

### Added

- **Google Drive backup.** The app could restore from Drive but had no way to
  create a backup; Settings → Data now has "Back up to Google Drive" and
  "Restore from Google Drive". The backup serialises every user-owned table
  (format v4) inside one Room transaction, and restore (a replace, not a merge)
  asks for confirmation first.
- **Currency picker.** 30 currencies, captured offline as a source constant
  (no runtime network), with the device currency preselected and first. A
  fourth onboarding page and a Settings → Finance row host the same list, plus
  a "Match my device" reset. Formatting only — **no FX conversion, and the
  picker says so**.
- **Signed, approval-gated builds for PRs to `main`.** The release workflow now
  also runs for main-targeting pull requests, so a signing regression is caught
  before merge. Releases are still tag-driven.
- **Release signing moved to a protected GitHub environment**: required
  reviewer, restricted to `main`, `v*` tags and main-targeting PR refs.
- **The test suite grew 256 → 350** (real-asset decode, Room in-memory round
  trips, ingest planner, retention, ViewModel and repository-batch tests), and
  `tools/check_privacy_claims.sh` joins `check_license.sh` in CI: an absolute
  privacy claim without its exception now fails the build.

### Changed

- **Build flavors renamed: `free`/`play` → `dev`/`prod`**, with exactly four
  variants (dev/prod × debug/release). The dev build has a `.dev` application
  id and an "AuraSpend Dev" label so it can sit beside the store build; prod is
  the only distributed build. The `benchmark` build type was removed and the
  macrobenchmark module now links the prod release variant. See
  [ADR 0010](docs/adr/0010-dev-prod-flavors.md).
- **Public wording is honest about distribution**: "Download APK" claims are
  gone from the landing page, README and terms until a release is actually
  published ("build from source; the Play listing is staged, not published").
- **The privacy copy is qualified in-app and in the policy**: the only upload
  is the Drive backup the user starts; the policy now lists the
  unrecognized-message table and states the 30-day purge.
- **`secrets.properties.example` no longer lists `WEB_CLIENT_ID` /
  `DRIVE_API_KEY`** — nothing ever read them.
- The shipping variant removes the `profileable` manifest tag (a profileable
  release build allows heap dumps of the decrypted database); the dev flavor
  keeps it for baseline-profile generation.
- Lottie (attributed but never in the build) and its licence text are removed,
  and every attribution was re-checked with `tools/check_license.sh`.

### Fixed

- **The flagship on-device categoriser was inert in production.** The centroid
  asset is little-endian; the reader parsed big-endian, failed, and the failure
  was swallowed into `model = null` while settings said "ready". The codec now
  validates bounds and layout, the asset SHA-256 is pinned, a test decodes the
  real asset, and readiness reflects a failed load. Measured accuracy is
  unchanged (regex floor 13.8 % exact; fused 16.9 %, 0 destroyed, 5 rescued) —
  the fix made the numbers real.
- **The model's discard gate was dead code.** It reported the class probability
  instead of confidence in the emitted verdict, so the 0.9 threshold could
  never fire; it now converts via `verdictConfidence`, and a test fails if the
  gate becomes unreachable again.
- **A duplicate `sourceSmsId` could delete the user's edited transaction.**
  Transaction writes used `REPLACE` (delete-then-insert in SQLite); writes are
  now update-if-present, insert-if-absent, and CSV import is one all-or-nothing
  batch instead of a per-row loop.
- **A fresh install never ingested its SMS history.** A single watermark
  advanced past everything older than the newest 500 messages; the scan now
  keeps a high-water mark plus a downwards history walk that runs only when the
  live queue is empty.
- **Deposits and refunds with a balance tail were dropped before parsing**, and
  sender-first routing had zero production callers (three bank parsers were
  unreachable). Both fixed; the paste path, pipeline and evals now pass the
  sender.
- **Triage said "Saved" before the save happened**; the confirmation event now
  fires only after the transaction is written, and failures surface as errors.
- **Restore re-imported unmasked message bodies** from pre-masker backups;
  restore now masks the SMS queue and unrecognized messages on the way in.
- **The 30-day unrecognized-message purge was never called**; it now runs on
  the periodic worker tick — and the SMS queue is explicitly never swept.
- **A v1 database could have been destructively wiped instead of migrated.**
  The 2→3 migration is added, destructive fallback is limited to v1, and Room
  schemas are exported (`app/schemas/`) for review.
- Repository writes from UI were unguarded; every composable write now
  degrades to a banner or stays open with a reason (Recurring and Budget deletes
  gained their missing confirmation dialogs).
- Hardcoded `₹` removed from chrome (all money text follows the theme's
  currency); duplicate keyword-map key removed with a guard test; ~30 EN/HI
  strings localized (parity 489/489).
- **The R8 and native-runtime audits are now CI gates.** The native audit's
  `nm` probes had ignored their arguments, so it could not fail; fixed and run
  against both shipped arm64 libraries, with ONNX Runtime's loader exception
  named, evidence-gated and documented.

### Removed

- Dead code the review found: duplicate-detection stubs, the unreachable
  duplicate dialog, `MessageDedup`, `searchTransactions`, `nextScanCursor`
  (whose premise *was* the ingest bug), `CurrencyStyle.supported`, and the four
  unreferenced animation assets.

### Security

- Signing secrets live in the protected `release` environment (required
  reviewer; `main`, `v*` and main-PR refs only; forks never receive them).
- The production manifest no longer allows runtime heap profiling.
- Privacy claims are enforced by a build-time check, not review comments.

## [0.1.1] — 2026-09-30

Substantial pre-1.0 release. The headline is that the on-device categoriser
shrank from 468 MB to 22 MB, and the project changed licence.

### Changed

- **Licence: Apache-2.0 → AGPL-3.0-or-later.** So that a modified AuraSpend
  offered to users over a network must offer its source too, which Apache-2.0
  does not require. Irreversible for this code. See
  [ADR 0009](docs/adr/0009-agpl-3.0-relicensing.md), which also records what the
  change does *not* buy.
- **On-device categoriser: 468 MB generative model → 22 MB int8 encoder.**
  `EmbeddingClassifier` does nearest-centroid classification over ONNX Runtime
  and a quantised `all-MiniLM-L6-v2` sentence encoder, replacing a bundled
  Qwen/llama.cpp. Five candidate runtimes were measured; see
  [docs/evals](docs/evals/README.md).
- **Two ABIs instead of four** (`arm64-v8a`, `armeabi-v7a`). AAB 35.4 → 20.5 MB,
  APK 78.8 → 37.2 MB. ChromeOS is deliberately unsupported.
- The model is now downloaded at runtime after an explicit opt-in, and its
  SHA-256 is verified against a pinned digest before use.

### Fixed

- **A fresh install silently downloaded the 22 MB model** and enabled auto-read
  with no prompt. Consent was a `LaunchedEffect` that auto-accepted; it is now a
  tap on an inline card.
- **Swipe-to-save and swipe-to-delete were silent no-ops.** Both used
  `confirmValueChange`, deprecated without replacement in this Compose version,
  so the callback was never invoked — the row animated to its anchor, painted a
  coloured background, and changed nothing. On Activity that meant a transaction
  stayed in the database while the UI implied otherwise. Both now drive off the
  settled state, and both are undoable.
- **Triage inbox never drained.** Saved and dismissed messages stayed listed
  forever. They now leave the list, and undo brings them back. A dismissed
  message was also indistinguishable from a ready-to-save one, so "Save All"
  could resurrect one; dismissed now has its own status.
- **Plan reported ₹0 while Dashboard reported real spend** — a stale
  `spentAmount` column.
- **Dashboard and Plan disagreed on recurring totals** (₹3,745 vs ₹2,370.90).
- Unguarded `Enum.valueOf` calls in `Mappers.kt` — one corrupt value could brick
  the dashboard.
- Transport category showing `0%` alongside ₹2,795.
- A `↑46843%` delta in the Insights header.
- Settings and Quick Add ignored bottom system-bar insets.
- Emoji rendered as a monochrome Android robot instead of the intended glyph.
- Remaining ASCII minus signs in money strings, replaced with U+2212.

### Added

- **Open-source licenses screen** (Settings → About). Ships the full AGPL-3.0
  text and third-party attributions in-app, which AGPL-3.0 §4 requires. Before
  this the app displayed only the string `Apache-2.0` with no way to read
  anything.
- **A CLA with copyright assignment**, so contributions can be relicensed as a
  whole later. Under AGPL this is an obligation, not a formality: the 0.1.1
  relicensing was only possible because there was a single copyright holder.
- `tools/check_license.sh`, run in CI. Fails if the licence string is
  inconsistent across `LICENSE`, `README`, both string locales, the splash
  footer, the website, and the legal pages, or if a dependency has no
  third-party attribution. The licence had already drifted across eleven files.
- `tools/verify_r8_release.sh` and `tools/r8_scores.py` — release verification
  against the Google Play technical requirements.
- Demo data seeding (`tools/seed_demo_data.sh`) for manual testing.

### Verified

- Regex baseline: 13.8% exact match, type 95.4%, category 36.9%. Pinned by
  `RegexBaselineEvalTest` so the regex layer cannot regress.
- The shipped encoder destroys **0/46** transactions, where SmolLM2 destroyed
  43/46, Qwen2.5-0.5B 8/46, and FunctionGemma-270M 5/46. `mayDiscard` now
  requires both `isTransactionProbability >= 0.9` and an unparsed amount.
- Release bundle: 3.68 MB uncompressed DEX, so Play's February 2027 ≥25%
  shrinking floor does not bind. APK is 16 KB page-size aligned, and the JNI
  classes ONNX resolves at `JNI_OnLoad` survive R8 un-renamed.
- 274 unit tests, 0 failures. Screenshot baselines cover `DashboardScreen` in all
  three themes.

## [0.1.0] — 2026-05-13

First alpha. Feature-complete for its scope: Material 3 UI, bank SMS
classification, budgets, subscriptions, savings goals, and Google Drive backup.
Licensed under Apache-2.0.

[Unreleased]: https://github.com/auraspend/auraspend/compare/v0.1.3...HEAD
[0.1.3]: https://github.com/auraspend/auraspend/compare/v0.1.2...v0.1.3
[0.1.2]: https://github.com/auraspend/auraspend/compare/v0.1.1...v0.1.2
[0.1.1]: https://github.com/auraspend/auraspend/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/auraspend/auraspend/releases/tag/v0.1.0
