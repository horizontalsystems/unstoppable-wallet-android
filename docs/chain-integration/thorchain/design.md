# THORChain: node bonding and RUNEBond

THORChain is already in the app. This file covers one change to it: bonding
RUNE to a node, unbonding, and finding a node through RUNEBond. It was written
on 2026-12-21, after the code, from the decisions taken while building. The
process asks for it before the code; that order was missed.

App branch `thorchain-bonding` (PR 10089), kit branch `node-bonding` (PR 5 of
`thorchain-kit-android`). Paths below are relative to
`walletkit-chain-thorchain/src/main/java/io/horizontalsystems/walletkit/`
unless they start with `kit:` (the kit's
`thorchainkit/src/main/java/io/horizontalsystems/thorchainkit/`) or
`walletkit/`.

## What the chain does

- **Bond**: a `MsgDeposit` of RUNE with the memo `BOND:<node>`. The node must
  list the sender as a bond provider; otherwise THORNode refuses the deposit
  and refunds it less the fee.
- **Unbond**: a `MsgDeposit` of zero RUNE with the memo
  `UNBOND:<node>:<base units>`. An amount of `0` returns the whole bond.
  THORNode refuses it while the node is Active or Ready, and while a vault
  migration is under way.
- **Rewards** are added to the bond at each churn by THORNode. Nothing is
  claimed.
- **RUNEBond** is a third-party directory, not part of the chain. A node
  operator lists a node; a user asks to be whitelisted by sending 0.1 RUNE or
  more (`MsgSend`) to RUNEBond's fixed address with the memo
  `TB:WHT:<node>:<provider>:<base units>`. The operator then adds the user as
  a bond provider on chain. RUNEBond's API is read-only.

## Analogs

- Transactions: the app's own RUNE send (`ThorchainAdapter.send`,
  `SendConfirmationScreen`). Bond and unbond use the same account, sequence,
  fee and broadcast path in the kit.
- Balance row: the locked amounts of Zcash, Monero and Bitcoin on the token
  page (`BalanceData` parts).
- Nothing in the app is a close analog of a third-party directory whose data
  decides where a payment goes. Swap providers are the nearest (ACC-4).

## Delta matrix

| # | Area | Analog does | Bonding does | Why | Checklist | file:line |
|---|---|---|---|---|---|---|
| 1 | Node address typed by the user | Send: the kit's bech32 parser, prefix by network | Same parser, same call | Same as analog | ADDR-1 | `core/adapters/ThorchainAdapter.kt:140`, `:189` |
| 2 | Addresses from RUNEBond (node, operator, provider) | n/a | Parsed by the kit's parser; kept in the kit's written form; an entry whose address fails is dropped | RUNEBond validates nothing; a malformed entry must not become a node the user can pay to | ADDR-1, ADDR-2 | `core/providers/RunebondModels.kt:205` |
| 3 | Alternate address formats | Send: only bech32 `thor1…` | Same; upper-case bech32 is accepted and lower-cased by the parser | Same as analog | ADDR-3 | `kit:models/Address.kt:33` |
| 4 | Memo required by the recipient | Send: optional memo | Bond, unbond and the request cannot be sent without their memo: it is built by the code, never typed | The memo is the instruction; a deposit without it is refunded less the fee | ADDR-4 | `kit:transaction/BondMemo.kt:22`, `modules/thorchainbond/ThorchainWhitelistRequestRules.kt:48` |
| 5 | Amount types | `BigDecimal` in the app, `BigInteger` base units in the kit | Same | Same as analog | AMT-1 | `modules/thorchainbond/ThorchainBondAmounts.kt:19` |
| 6 | Amount finer than one base unit | Send: rounded down by the amount input | Refused with an error, on bond, unbond and request | An unbond amount cut to 0 means "unbond everything" on chain | AMT-2, TX-7 | `modules/thorchainbond/ThorchainBondAmounts.kt:15` |
| 7 | "Unbond all" | n/a | An unbond of the whole bond the form showed, or more, is sent as `0`, the chain's "everything". Whether it is the whole bond is settled against the figure the form showed, before the node is read again at the moment of sending. Any smaller amount is sent as the exact figure | Rewards are added to the bond between the read and the send; an exact figure would leave a remainder to be fetched by a second unbond. The confirmation page shows the figure the user entered, and the chain returns that or more | AMT-2, TX-1 | `modules/thorchainbond/ThorchainBondService.kt` (`send`) |
| 8 | Limits shown with fiat | n/a | The node's minimum bond, target bond and RUNEBond's intended amount are shown in RUNE only | They are limits and intentions, not holdings | AMT-3 | `modules/thorchainbond/ThorchainBondNodePage.kt` |
| 9 | Decimals | Kit constant 8 | Same; RUNEBond's base-unit strings are parsed as integers and scaled by 8 | Same as analog | AMT-4 | `core/providers/RunebondModels.kt:114` |
| 10 | History rows | One row per transaction | Bond and unbond are one row each, in the RUNE wallet and in "All"; a request to RUNEBond is the same send row with the title "Whitelist request" | One on-chain transaction, one row | HIST-1, HIST-2 | `core/adapters/ThorchainTransactionConverter.kt:41`, `:66` |
| 11 | Amount of an unbond row | n/a | The amount Midgard reports as returned. Only an unbond that returned nothing (refused) shows the amount its memo asked for, and is marked failed | The memo carries what was asked for, and `0` for "everything"; the chain may return a different amount | HIST-3 | `core/adapters/ThorchainTransactionConverter.kt:107` |
| 12 | Refused bond or unbond | n/a | Shown as a failed bond or unbond row, not as a transfer. Midgard reports a refused deposit as an action of type `failed`; one the wallet sent itself is also marked failed by the kit when THORNode reports a non-zero code. A failed unbond shows the amount its memo asked for | The fee is spent, nothing moved | HIST-4 | `core/adapters/ThorchainTransactionConverter.kt:41` |
| 13 | Who counts as a whitelist request in history | n/a | Only a send from this wallet to RUNEBond's fixed address with a `TB:WHT:` memo whose node is a valid address and whose provider field is empty or this wallet's address | Anyone can send the wallet a transaction with such a memo, and the wallet can send one for another address; neither is this wallet's pending request | HIST-6 | `core/providers/RunebondModels.kt` (`RunebondMemo.parse`), `core/providers/RunebondRequests.kt:24` |
| 14 | What is signed | Send: amount, recipient, memo from the confirmation data | Bond: node and amount shown. Unbond: node and amount shown, except the whole bond, which is signed as `0` (row 7). Request: recipient is the app's constant; the amount is what RUNEBond's `config` asks for, at most 1 RUNE; both and the memo are shown on the confirmation page | The user confirms the values the kit signs | TX-1 | `modules/thorchainbond/ThorchainBondViewModel.kt`, `modules/thorchainbond/ThorchainWhitelistRequestViewModel.kt` |
| 15 | Where the request's recipient comes from | n/a | From a constant in the app. RUNEBond's `config` answer is compared with it and the request is refused if they differ. The amount RUNEBond asks for is honoured only up to 1 RUNE | The API key is public; whoever answers for RUNEBond must not be able to name a recipient or an amount | TX-1, ACC-4 | `core/providers/RunebondModels.kt:25`, `:31`, `core/providers/RunebondProvider.kt:46` |
| 16 | Chain id | In the sign doc, set by the kit | Same | Same as analog | TX-2 | kit, unchanged |
| 17 | Balance check | Send: `available ≥ amount + fee` | Bond: `available − fee`. Unbond: `available ≥ fee`, and the amount at most the bond on that node. Request: `available ≥ 0.1 + fee` | An unbond moves no coins but pays the fee from spendable RUNE | TX-3 | `modules/thorchainbond/ThorchainBondService.kt:110`, `:136` |
| 18 | Rules THORNode would refuse | n/a | Checked before signing against the node's current state: not a provider of the node, node Active or Ready on unbond, node gone | The refusal costs the fee and, on a bond, comes back as a refund the user did not expect | TX-3 | `modules/thorchainbond/ThorchainBondService.kt:121` |
| 19 | Ambiguous submit | Send: the kit throws `PossiblyAccepted`; the app shows "may have been sent" | The kit records the transaction as pending in that case, and carries a started send through when the caller is cancelled (the user leaves the screen). The app shows the same caution and disables sending again on that page; a form opened later for the same node is held while a bond or unbond of the last hour is still pending in the history | A bond sent twice locks twice the amount, and it cannot be taken back while the node is active | TX-4 | `kit:transaction/SentRecord.kt`, `modules/thorchainbond/ThorchainSendFailures.kt`, `modules/thorchainbond/ThorchainUnsettledBonds.kt` |
| 20 | Pending record and retry | Send: recorded after the broadcast answers; a retry builds a new transaction | Same. Not written before submit, so a process killed between broadcast and record leaves no row until Midgard reports the transaction; a retry is a new transaction with a new sequence | Same as analog. The full TX-4 rule is not met by THORChain in the app at all; it is a change to the kit's send path and is left for a separate task | TX-4 | `kit:ThorchainKit.kt` (`sent`) |
| 21 | Pending marked failed | Kit: Midgard `failed` action | The same, and new with this change: a transaction the kit recorded itself is marked failed when THORNode reports it with a non-zero code, or answers "not found" 30 minutes after it was sent. A lookup that throws decides nothing | A refused deposit must not stay pending; "not found after expiry" is the chain's explicit answer | TX-5 | `kit:sync/TransactionSyncer.kt` (`failedOnChain`) |
| 22 | Sequence | Kit reads the account's sequence per send | Same path | Same as analog | TX-6 | kit, unchanged |
| 23 | Field ranges | Kit checks amounts | Unbond amount must be a non-negative whole number of base units and fit the memo; the request's amount likewise | See row 6 | TX-7 | `modules/thorchainbond/ThorchainBondAmounts.kt:19` |
| 24 | Bonds source | n/a | Midgard `v2/bonds/{address}` names the nodes that list the address; THORNode `node/{address}` gives each bond and status, and its provider list decides whether the address is on the node at all. Midgard is asked on the first sync, after the wallet's own bond, on refresh, and every five minutes; the nodes are read on every sync | THORNode has no per-address query. Midgard keeps no index either: it reads the full node list from its THORNode on each call, so it is current but costly, and is not asked every 15 seconds | NET-1, NET-3 | `kit:network/MidgardApi.kt:19`, `kit:account/BondManager.kt` |
| 25 | A node bonded to since the last reading of Midgard | n/a | Tracked by the kit from the moment the bond is sent, and read from THORNode on the next sync | Midgard is read every five minutes; the bond must show at once. Also the only way such a node appears while Midgard is down | NET-1 | `kit:account/BondManager.kt` (`track`) |
| 26 | "No data" from THORNode for a node | n/a | A missing node is "not a node" and its pending reward is zero; a failed read keeps the last values | See the comment at the line | NET-4 | `modules/thorchainbond/ThorchainBondsViewModel.kt:214` |
| 27 | RUNEBond unreachable | n/a | Requests and earnings are shown as unavailable with a notice, not as none. Bonding by typed address still works | "No requests" and "RUNEBond did not answer" must look different | NET-1, NET-4 | `core/providers/RunebondProvider.kt:66`, `modules/thorchainbond/ThorchainBondsViewModel.kt` |
| 28 | RUNEBond paging and rate limit | n/a | One page of at most 200 requests; a 429 stops calls for `Retry-After`, capped at one hour | No loop to cap; the key is shared by every install | NET-2, NET-3 | `core/providers/RunebondProvider.kt:114`, `:128` |
| 29 | Custom node URL | Not offered for THORChain | Not offered for RUNEBond either | Same as analog | NET-5 | n/a |
| 30 | What RUNEBond learns | n/a | The wallet's address, only while the Bonding page or a node page is in front; never in the background, never for Maya or a token | The address is sent to a third party; the user must have opened bonding for that to happen | n/a (privacy) | `modules/thorchainbond/ThorchainBondsViewModel.kt:94`, `:117` |
| 31 | Watch accounts | Send is hidden | Can read bonds, nodes and earnings; no bond, unbond or request button, and the forms are not reachable | A watch account has no signer | ACC-1 | `modules/thorchainbond/ThorchainBondsViewModel.kt:38`, `modules/thorchainbond/ThorchainBondNodeViewModel.kt:99` |
| 32 | Backup | No account type added | Hidden nodes are not in the backup | A display preference; losing it shows the nodes again | ACC-2 | n/a |
| 33 | Account deleted | The kit's database was left on the device | The kit's database (balances, bonds, history) and the account's hidden nodes are removed, for THORChain and Maya | The database now also says which nodes the account bonded to | ACC-3 | `chain/thorchain/ThorchainChainPlugin.kt:99` |
| 34 | Swap and CrossPay | Unchanged | Unchanged | Not touched by this change | ACC-4 | n/a |
| 35 | WalletConnect | Not supported for THORChain | Unchanged | n/a | ACC-5 | n/a |
| 36 | Bonded RUNE in the balance | Zcash and Monero: locked parts are added to the total | `BalanceData.bonded` is part of the total, shown in its own row under the buttons | It is the user's RUNE, not spendable until unbonded | n/a | `walletkit/core/Interfaces.kt:330`, `chain/thorchain/ThorchainBondedCell.kt` |
| 37 | Next reward | n/a | The node's current award split by the wallet's share after the operator fee, as THORNode pays it. No yearly rate is shown | The reward matches what the chain pays. A rate cannot be read from it: the award does not start at zero after a churn (review C-2). The Net APR this change first shipped was removed | n/a | `kit:models/NodeInfo.kt`, `modules/thorchainbond/ThorchainBondsViewModel.kt` |
| 38 | Total earned | n/a | From RUNEBond's `rewards` endpoint, which reports for any address | THORNode keeps no history of awards per provider | n/a | `core/providers/RunebondProvider.kt` |
| 39 | Derivation and parity | Unchanged | Unchanged | No key or address change | PAR-1 | n/a |
| 40 | iOS | n/a | Bonding is not in the iOS app. Test tags were named here first; iOS `TestTags.swift` has none for bonding | To be handed over with this file | PAR-2, PAR-3 | `walletkit/uiv3/TestTags.kt` |
| 41 | Bonded amount before the first reading | n/a | "---" on the token page and the Bonding page until Midgard has answered once or nodes are stored; the total balance cannot show a part as unknown and leaves the bond out until then | A failed first reading must not read as "nothing bonded" | NET-1, NET-4 | `kit:account/BondManager.kt` (`bondsKnownFlow`), `modules/thorchainbond/ThorchainBondAmounts.kt` (`total`) |
| 42 | An operator's unbond for another provider | n/a | `UNBOND:<node>:<amount>:<provider>` sent by this wallet for another address shows the provider as where the RUNE went, not as RUNE returned to this wallet | The chain pays the provider; Midgard lists the action under the operator | HIST-3 | `core/adapters/ThorchainTransactionConverter.kt` (`bondRecord`), `kit:transaction/BondMemo.kt` |
| 43 | Maya | Shares the converter | Bond rows are made only where the network bonds its native coin; Maya's `BOND`/`UNBOND` memos carry an asset and liquidity units and stay on the generic path | Read as RUNE bonds they showed liquidity units as CACAO | HIST-3 | `core/adapters/ThorchainTransactionConverter.kt` (`isBondAction`) |
| 44 | Node state at the moment of signing | n/a | The node is read again in `send()`; when it no longer allows the action nothing is signed | A churn or the operator can change the node between the form and the confirmation; a refused transaction costs the fee | TX-3 | `modules/thorchainbond/ThorchainBondService.kt` (`send`) |
| 45 | Approves | n/a | THORChain has no approvals | n/a | HIST-5 | n/a |
| 46 | Token identity | n/a | Bond rows are always the native coin; no issuer-bearing asset is added | n/a | HIST-7 | n/a |

## Decisions a reviewer should question

- Row 15: the recipient is a constant. If RUNEBond moves its address, requests
  stop until the app is updated.
- Row 20: TX-4 is met only in part: no record before submit, no resending of
  the same bytes.
- Row 7: the amount confirmed and the memo signed differ when the whole bond
  is unbonded (`0` is signed), and the confirmation page does not say so.
- Row 18: the pre-checks do not cover a paused bond or unbond (Mimir
  `PAUSEBOND`, `PAUSEUNBOND`), the maximum bond, or a node still in a retiring
  vault.
- Row 37: no rate is shown. One from completed churn periods needs node
  reads at past heights.
- Row 30: nothing on the Bonding page tells the user that the address is sent
  to RUNEBond.
- A node that whitelists the wallet unasked appears among its nodes (review
  S-1); the user can hide it.
- The RUNEBond API key is in the public repository, by the team's decision.

The review of this change is in [review.md](review.md), the history vectors in
[test-vectors.md](test-vectors.md).
