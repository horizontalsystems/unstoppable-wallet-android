# THORChain bonding: review

Review of the node bonding and RUNEBond change, run on 2026-12-21 with the
`/chain-review` skill: four reviewers with one role each, then a separate
verifier for every finding rated High or Medium.

- Reviewed: app `dbbf60262` (branch `thorchain-bonding`, base `9f38599a4`),
  kit `1edaeab` (branch `node-bonding`).
- `design.md` existed when the review ran but had been written after the code
  and from memory. Seven of its rows did not describe the code; the reviewers
  reported each (A-2, A-6, A-9, C-8, R-7) and the rows are corrected.
- `test-vectors.md` did not exist when the reviewers ran. It was written the
  same day and its result is part of this file (T-1, C-4).
- Fixes named below are commits made after the review, up to app `4bb0570be`
  and kit `165fcb0`. They were not reviewed a second time by this process; the
  pull request's automated reviewer read them and found four defects in them,
  listed at the end of section 2.

Paths: `APP` = `walletkit-chain-thorchain/src/main/java/io/horizontalsystems/walletkit/`,
`KIT` = `thorchainkit/src/main/java/io/horizontalsystems/thorchainkit/` in
`thorchain-kit-android`, `WK` = `walletkit/src/main/java/io/horizontalsystems/walletkit/`.
Line numbers are those of the reviewed commits.

## 1. Checklist coverage

### Correctness (ADDR, AMT, HIST)

- ADDR-1 · applies · ok — `APP/modules/send/address/ThorchainAddressValidator.kt:11-17`, `APP/core/adapters/ThorchainAdapter.kt:140-142`, `KIT/models/Address.kt:33-49`, `KIT/crypto/Bech32.kt:21-44`; RUNEBond addresses `APP/core/providers/RunebondModels.kt:205-209`
- ADDR-2 · applies · ok — `KIT/ThorchainKit.kt:220`, `RunebondModels.kt:206`, `KIT/transaction/BondMemo.kt:22,27`
- ADDR-3 · applies · ok — `Address.kt:33-49`; a valid address that is not a node is refused before signing, `APP/modules/thorchainbond/ThorchainBondService.kt:118`
- ADDR-4 · applies · ok — `BondMemo.kt:22-28`, `KIT/transaction/TransactionSender.kt:44-54`, `APP/modules/thorchainbond/ThorchainWhitelistRequestRules.kt:48-56`
- AMT-1 · applies · ok — `APP/modules/thorchainbond/ThorchainBondAmounts.kt:19-20`, `RunebondModels.kt:196-200`
- AMT-2 · applies · C-1 — amounts below one base unit are refused, `ThorchainBondAmounts.kt:15-20`
- AMT-3 · applies · ok — `ThorchainBondNodeViewModel.kt:62-63`, `ThorchainBondsViewModel.kt:166`, `ThorchainBondNodesViewModel.kt:40`
- AMT-4 · applies · ok — `KIT/network/Network.kt:47`, `RunebondModels.kt:102`, `ThorchainAdapter.kt:192`
- HIST-1 · applies · ok — `APP/core/adapters/ThorchainTransactionConverter.kt:134`, `ThorchainTransactionsAdapter.kt:71-84`. Bond rows are under neither the Incoming nor the Outgoing filter
- HIST-2 · applies · ok for bond and unbond; C-5 for `REBOND`
- HIST-3 · applies · C-3, C-4; the wallet's own unbond is ok, `ThorchainTransactionConverter.kt:117-128`
- HIST-4 · applies · ok — `ThorchainTransactionConverter.kt:100-104`; Midgard type `failed` checked on tx `A9AFEA02…`
- HIST-5 · n/a (THORChain has no approvals)
- HIST-6 · applies · ok — `ThorchainTransactionConverter.kt:66-67,100-104`, `RunebondRequests.kt:24-27`; provider field C-7
- HIST-7 · n/a (bond rows are always the native coin), except C-3

### Security (TX-1, TX-2, HIST-6, HIST-7, ACC)

- TX-1 · applies · S-5 for unbond; otherwise ok — `ThorchainBondViewModel.kt:115-131` against `ThorchainBondService.kt:70-76`; `ThorchainWhitelistRequestViewModel.kt:147-164` against `:166-180`; `RunebondModels.kt:25,31,112-124`
- TX-2 · applies · ok — `KIT/transaction/TransactionSender.kt:70-81`, `KIT/network/Network.kt:37`
- HIST-6 · applies · S-1, S-8; history rows ok — `ThorchainTransactionConverter.kt:66-67,100-104,114-123`
- HIST-7 · n/a (no token or issuer added)
- ACC-1 · applies · ok — `ThorchainBondsViewModel.kt:38,202`, `ThorchainBondsPage.kt:178,267`, `ThorchainBondNodeViewModel.kt:99`, `ThorchainAdapter.kt:46-51`
- ACC-2 · n/a (no account type added; hidden nodes are left out of the backup by decision)
- ACC-3 · applies · S-6
- ACC-4 · n/a for swap and CrossPay; the same rule for the request is ok, `RunebondModels.kt:25,116`, `ThorchainWhitelistRequestPage.kt:284-288`
- ACC-5 · n/a (no WalletConnect for THORChain)

### Resilience (TX-3 … TX-7, NET)

- TX-3 · applies · R-5 for the node rules; balance rules ok — `ThorchainBondService.kt:110,136-137`, `ThorchainWhitelistRequestRules.kt:30`
- TX-4 · applies · R-1, R-2 — the recorded path is ok, `KIT/transaction/SentRecord.kt:13-23`, `KIT/ThorchainKit.kt:265-290`, `APP/modules/thorchainbond/ThorchainSendFailures.kt:30-51`
- TX-5 · applies · ok — `KIT/sync/TransactionSyncer.kt:274-292`
- TX-6 · applies · ok — `KIT/transaction/TransactionSender.kt:30,61-88`, `ThorchainBondViewModel.kt:135`
- TX-7 · applies · ok — `ThorchainBondAmounts.kt:15-20`, `BondMemo.kt:25-27`, `TransactionSender.kt:45`, `RunebondModels.kt:252-256`. No memo length check of its own
- NET-1 · applies · R-3; ok elsewhere — `KIT/account/BondManager.kt:115-140`
- NET-2 · applies · ok — `TransactionSyncer.kt:164,211`, `APP/core/providers/RunebondProvider.kt:128`
- NET-3 · applies · R-4; ok for the node bonded to moments ago — `BondManager.kt:38-41,55-59,96-112`
- NET-4 · applies · R-3, R-8; ok with a stated reason at `ThorchainBondsViewModel.kt:211-224`, `RunebondProvider.kt:46-56`
- NET-5 · n/a (the change adds no custom URL)

### Adversary (the delta matrix)

- Rows 1–6, 8–10, 15, 16, 22, 23, 26–29, 31, 34–36, 38, 39 · code matches · ok
- Row 7 · code differs (the whole bond is signed as `0`) · A-2
- Row 11 · code differs (shows the returned amount) · A-6
- Row 12 · code differs · A-9
- Row 13 · code differs (provider field unchecked) · A-9
- Row 14 · code differs · A-2, A-9
- Row 17 · code matches · A-8
- Row 18 · code matches as listed, incomplete against the chain · A-7
- Row 19 · code differs in part · A-1
- Row 20 · code matches · A-1
- Row 21 · code differs (the kit did change) · A-9
- Row 24 · code matches, the reason was false · A-3
- Row 25 · code matches, the premise was false · A-3
- Row 30 · code matches, with one extra read · ok (see S-2)
- Row 32 · could not check (no backup code in the diff)
- Row 33 · code differs · A-5
- Row 37 · reward matches the chain; "shown as an estimate" does not · A-4
- Row 40 · Android tags present; iOS could not be checked
- No row: HIST-5, HIST-7, NET-3 for the bond source (rows 45, 46 and 24 added)

## 2. Decision log

Every kept finding. Decisions are the developer's: `fixed`, `tech debt` or
`rejected`. "Proposed" says what is already on the branch.

| ID | Finding | Verifier | Decision | Proposed | Where |
|---|---|---|---|---|---|
| R-1, A-1 | Leaving the screen while a bond is being broadcast drops it without a trace: no pending row, no tracked node, no caution. Ordinary RUNE sends share it. Rated High by both reviewers | confirmed, reproduced with a kit test; rated Medium: two Back presses inside the window, and the row returns once Midgard reports | pending | A started send is carried through and recorded whatever happens to the caller. Not covered: a process killed between broadcast and record (design row 20) | kit `043eb82` |
| R-2 | The "may have been sent" block is lost by leaving the form and opening it again | confirmed; Low-Medium | pending | The form is held while a bond or unbond of the last hour to the node is pending in the history | app `c2257e464` |
| R-3, A-3 | A failed first reading of the bond list shows "Bonded 0 RUNE" with the wallet synced | confirmed; Low-Medium | pending | "---" until the list was read once. The total balance still leaves the bond out until then | kit `7c93c9f`, app `26fabd52f` |
| R-4 | The bond list was read from Midgard every 15 s for every RUNE wallet; a 429 is not failed over | load confirmed; impact on balance and sends refuted for the app (see 3) | pending | Midgard is asked on demand and every five minutes. 429 handling in the kit's failover is unchanged; it predates this change | kit `7c93c9f` |
| A-3 | Midgard `v2/bonds` is a pass-through of THORNode's node list, not an index; the "lag" the tracking was written for does not exist; the legacy-operator branch could not be reached | confirmed on all five points; Low | pending | The node's own provider list decides; comments corrected. An operator on a node with an empty provider list (13 on mainnet) still sees no bond | kit `7c93c9f` |
| C-2 | Net APR is not a rate: THORNode's `current_award` does not start at zero after a churn. One hour after a churn the formula gives about 1,860 %, at 24 h 125 %, at 110 h 42 %, for a node whose last two periods paid 192 % and 55 % a year | confirmed from chain data | pending | Net APR removed from the page and the node rows; Next Reward stays. A rate from completed churn periods is not built | app `7772880a0` |
| A-4 | Next Reward and Net APR are not marked as estimates | confirmed; Medium-Low | pending | Net APR removed. Next Reward is still not marked as an estimate; it matched what the chain paid to within 0.01 RUNE one block before a churn | app `7772880a0` |
| C-3 | Maya unbond of liquidity units showed as "Unbonded 45,530 CACAO" | confirmed with a live Maya action | pending | Bond rows only where the network bonds its native coin | app `664234888` |
| A-5, S-6 | A deleted wallet's kit database, and its hidden nodes, stayed on the device | A-5 not sent to a verifier: fixed first | pending | Both are removed, for THORChain and Maya | app `dbbf60262`, `62f049908` |
| C-1, A-2, S-5, R-7 | Unbonding the whole bond signs `0`; the confirmation shows the figure | confirmed as behaviour; Low: the RUNE returns to the sender, never less than shown | pending | Design rows 7 and 14 corrected. The confirmation page still does not say "entire bond". A failed whole-bond unbond shows "0 RUNE" | `APP/modules/thorchainbond/ThorchainBondService.kt:79-82` |
| S-1 | A node that whitelists the wallet unasked appears among its nodes, under the name its operator gave it on RUNEBond, one tap from the bond form | confirmed in substance; Low-Medium | pending | none. The node can be hidden; the form shows its address in full | `APP/modules/thorchainbond/ThorchainBondsViewModel.kt:143-158` |
| S-2 | Opening the Bonding page sends the address to RUNEBond with no notice, also when there is no bond and no request | notice and calls confirmed; one part refuted (see 3); Low | pending | none | `ThorchainBondsViewModel.kt:94-115`, `strings.xml` `Thorchain_Bond_Description` |
| S-3 | An "Approved" request and its prefilled amount come from RUNEBond's answer alone | not verified (Low) | pending | none | `RunebondModels.kt:161-177` |
| S-4 | Operator-written description shown unfiltered; equal names look the same in the list | not verified (Low) | pending | Description cleaned and capped. No label, no address in the list row | app `91f9373cd` |
| S-7 | The operator fee is shown only when bonding; nothing says the operator can change it | not verified (Low) | pending | none | `ThorchainBondFormPage.kt:207-214` |
| S-8, C-7, A-9 | A request memo counted whatever provider it named | not verified (Low) | pending | The provider must be empty or the wallet; the node a valid address | app `a52a81aad` |
| S-9 | A bonded amount could come from Midgard alone and count in the total | not verified (Low) | pending | Dropped where the node answers. Midgard's amount is still used while the node cannot be read | kit `7c93c9f` |
| R-5 | The node's state was read once when the form opened | not verified (Low) | pending | Read again at the moment of signing | app `c8b1eb8da` |
| R-6 | A failed node read leaves a fixed-node form dead until reopened | not verified (Low) | pending | none | `ThorchainBondService.kt:56-61` |
| R-8 | A RUNEBond answer without its node list read as an empty directory | not verified (Low) | pending | An invalid answer, shown as a failure | app `7cf57687f` |
| R-9 | APR mixes the device clock with chain time | not verified (Low) | pending | Gone with the APR | app `7772880a0` |
| C-4, A-6 | An operator's unbond for another provider showed as RUNE returned to the operator's wallet (test-vector address 2) | failed vector, re-run after the fix: row and details name the provider | pending | Row "to <provider>", details unsigned with the address. The details label the amount "Sent" | kit `072154f`, app `88e5a9b87` |
| C-5 | `REBOND` shows as a plain send; the receiving address gets no row | not verified (Low) | pending | none. The generic path, older than this change | `ThorchainTransactionConverter.kt:44-69` |
| C-6, A-7 | Pre-sign checks miss paused bonding and unbonding, the maximum bond and a node still in a retiring vault; the fee is lost. Eight such failed bonds are on chain for one address | not verified (Low) | pending | none | `ThorchainBondService.kt:115-126` |
| A-8 | Bonding the maximum leaves no RUNE for the later unbond fee | not verified (Low) | pending | none | `ThorchainBondService.kt:110` |
| A-9, A-6, C-8 | Design rows 11, 12, 13, 14, 21 did not describe the code. Row 21 hid a TX-5 decision: the kit marks its own record failed when THORNode answers "not found" 30 minutes after sending | read against the code | pending | Rows rewritten | `design.md` |
| T-1 | On a watch wallet a plain tap on the right side of a zero-bond node hid it: the concealed Hide button took the tap | found and reproduced on the emulator while running the vectors | pending | The swipe row's card takes every touch; checked on the emulator | app `f773a7162` |

Before the review, from the checklist read against the earlier declined
comments: RUNEBond addresses validated in full (`276341b46`, ADDR-1), the
Bonded row's adapter race (`d47c22bdf`), and the reason for reading a vanished
node as zero reward (`f52fbb059`, NET-4).

After it, from the same pass over the declined comments: the node is read again
before a whitelist request is paid for, and nothing is sent when it already
lists the wallet (`06e310ef1`).

Found in the fixes above by the pull request's automated reviewer, and fixed:

- The re-read before signing (R-5) measured "the whole bond" against the fresh
  figure, so a bond that had grown was unbonded in part (`bc5aef17b`).
- `bondsKnownFlow` (R-3) turned true before the list was published, so a
  wallet with bonds showed zero while its nodes were read (kit `165fcb0`).
- A list holding only the node just bonded to was taken for the total
  (`011e2a2d7`).
- A time too far off to fit in milliseconds failed the whole request list; the
  narrowed catch came from the Detekt cleanup (`4bb0570be`).

## 3. Refuted, and severities lowered by a verifier

- **R-4, impact.** "With the quota spent, balance sync turns NotSynced and
  every send fails." Counterexample: the app sends THORNode traffic to Keplr,
  Rorcual and Liquify with its own key (`WK/core/managers/ThorchainRpcSourceManager.kt:43-56`),
  never to the public gateway. With the Midgard quota spent the syncer still
  ends Synced and sends work (`KIT/sync/Syncer.kt:111-113`,
  `KIT/sync/TransactionSyncer.kt:150-151`). One device cannot spend the Midgard
  quota by itself. Unknown: whether the gateway counts the quota per address
  or per the `x-client-id` header the kit sends; per header, all users would
  share it.
- **S-2, one part.** "The node page re-reads the wallet's requests while a
  confirmation page covers it." It reloads once, after a request was sent, from
  the cache (`ThorchainBondNodeViewModel.kt:44-46`,
  `ThorchainWhitelistRequestViewModel.kt:182`).
- **A-3, the proposed change.** Reading THORNode's full node list directly
  (462 kB gzipped) instead of Midgard's 180-byte answer was not taken.
- Rated lower than claimed: R-1 and A-1 High to Medium; R-2, R-3, S-1 to
  Low-Medium; S-2, A-2, A-3 to Low.

## 4. Paired platform

Bonding is not in the iOS app: `unstoppable-wallet-ios` has no `BOND` or
`UNBOND` code and no bonding test tags. No finding here can be checked against
an iOS implementation yet. The iOS developer's docs in docs-hub hold nothing on
bonding and no finding about this code (searched for "thorchain bond" and
"thorchain Android").

To check on iOS, because they are not about bonding:

- R-1: a send whose screen is closed during the broadcast. The iOS THORChain
  send path was not read.
- The address-poisoning dust seen on test-vector address 2 (0.001 RUNE from
  look-alike senders, shown as normal incoming). It predates this change on
  Android and is not fixed here.

## 5. Not reviewed, and why

- RUNEBond's API as it answers: field units, statuses, moderation of names and
  descriptions, redirects of logo and profile links, `Retry-After`. The
  reviewers were not allowed to call it. The key is public; the calls made by
  the app on the emulator were not part of this review.
- Nothing was built or run by the reviewers. One verifier ran a temporary kit
  test (R-1). The fixes were tested by unit tests and on an emulator by the
  developer's agent, not by a reviewer.
- THORNode rules were read from the `develop` and `mainnet` branches, not the
  deployed 3.22.3 tag.
- Bond Yield: with `BONDYIELDENABLED=1` a provider can have part of the reward
  paid out instead of added to the bond. How such payouts show in history was
  not established.
- Process death, restored navigation and switching accounts with a bonding
  page open.
- The existing RUNE send path beyond the chain id, and the kit's history
  paging (`WHERE timestamp < :from` can skip rows of the same second at a page
  boundary; older than this change).
- The translations of the new strings, in nine languages.
- A second review of the fixes.
