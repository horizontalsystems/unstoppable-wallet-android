# CashTokens: history test vectors

These vectors check that a payment with a CashToken shows once, in the wallet
of its token, with the amount of the token, and that the Bitcoin Cash wallet
shows it only when coins moved too. They do not cover the rest of the Bitcoin
Cash history, which this change does not touch.

Addresses are third-party and live. Add them as watch accounts for the BCH
column. The app cannot add a token to a watch account (row 25 of the delta
matrix), so the MUSD column comes from an instrumented test that enables the
MUSD wallet for the same account.

Chain snapshot: 2026-12-31 14:30 UTC. Transactions newer than the snapshot are
not part of the vector. Times are UTC; the app shows local time, so dates may
shift.

The token is MUSD, a dollar token with 6 decimals, category
`905c7a59452f4d2bad9a5d4938dd1c3e08aa77148b34d42ec5d5b7e419216e70`.

## Mechanics under test

| On the chain | What the wallet must show | Where in code |
|---|---|---|
| An output with a token has the token in front of its locking script | The output is found and its token is counted | kit PR 725, `TransactionExtractor` |
| Tokens go in and out of one transaction | One row with the difference | `CashTokenTransfer.kt` |
| An output with a token holds some satoshis too, 1000 in most wallets | No row in the coin wallet when nothing else moved | `TransactionInfo.movesCoins` |
| A swap moves tokens one way and coins the other | A token row in the token wallet, a BCH row in the coin wallet, and only the token row in "All" | `CashTokenRecord.kt` |
| A token that was not added | A BCH row with the satoshis that came with it | `CashTokenRecord.kt` |
| An NFT | Not shown and not counted. An output with an NFT is never spent | kit PR 725 |

Criteria for every address:

1. No hash appears twice in the coin wallet, in "All", or under the incoming
   and outgoing filters.
2. Amounts are at the right scale (6 decimals for MUSD, 8 for BCH).
3. A token with a real ticker and another category never mixes with the real
   one. It has its own category, so it has to be added by the user first.

## Address 1 — coins in, then three swaps

`bitcoincash:qrcw09600l7jga83c6e0ukpnvep99kftaqeh3yhwkp` · 4 transactions on
chain · 4 expected in the BCH wallet · 3 in the MUSD wallet

| UTC | Hash | On chain | In BCH wallet | In MUSD wallet | Why |
|---|---|---|---|---|---|
| 2026-12-31 04:39 | `3a74198e…e298` | +1.70971791 BCH | +1.70971791 | no | Coins only |
| 2026-12-31 04:53 | `24455c69…4777` | −0.05324757 BCH, +10.000001 MUSD | −0.05324757 | +10.000001 | Buys tokens |
| 2026-12-31 04:53 | `57708da2…3f99` | −1.45170723 BCH, −300.000001 MUSD | −1.45170723 | −300.000001 | Both go out |
| 2026-12-31 04:53 | `9050ddf8…bcb7` | −0.20476311 BCH, +290 MUSD | −0.20476311 | +290 | Buys tokens |

"All" has four rows: one in BCH and three in MUSD. Under "Outgoing" it has three:
−300.000001 MUSD, and the two purchases with their BCH side.

## Address 2 — a swap, then a payment in tokens only

`bitcoincash:qpr7ls6c6f9glsdz8v0kf7e7zhshr7647sjvsj5mrx` · 2 transactions on
chain · 1 expected in the BCH wallet · 2 in the MUSD wallet

| UTC | Hash | On chain | In BCH wallet | In MUSD wallet | Why |
|---|---|---|---|---|---|
| 2026-12-30 15:40 | `1e11ca5a…b247` | +0.055171 BCH, +25.062286 MUSD | +0.055171 | +25.062286 | Both come in |
| 2026-12-30 15:57 | `5920f877…8a7b` | −0.00001 BCH, −25.062286 MUSD | no | −25.062286 | The 1000 satoshis are the ones beside the tokens |

## Address 3 — tokens, coins and an NFT in one transaction

`bitcoincash:qqqrr0mnadk7chu9jkuc907trawwgl63jgmhv4m8tw` · 1 transaction on
chain · 1 expected in the BCH wallet · 1 in the MUSD wallet

| UTC | Hash | On chain | In BCH wallet | In MUSD wallet | Why |
|---|---|---|---|---|---|
| 2026-12-30 11:20 | `c515b6b4…43a2` | +0.1147156 BCH, +3.230566 MUSD, an NFT of `c05e2eb9…` | +0.1147156 | +3.230566 | The NFT adds no row |

## Runs

| Run | Platform | Build | Result |
|---|---|---|---|
| 2027-01-01 | Android 12 emulator | This change with kit PR 725 at `ddb6e3de` and market kit PR 170 at `809ac90d` | passed: every row, amount and filter of the three addresses as listed above, in the BCH wallet, the MUSD wallet and "All" |
| 2027-01-01 | Android 12 emulator | The same kits, after the fixes R-14 to R-18 of [review.md](review.md) | passed: the same rows, and every transaction once in "All" under "Incoming" and under "Outgoing". Wallet A of the next section showed the same 29 rows. No new payment, the code that sends did not change |
| 2027-01-01 | Android 12 emulator | The same kits, after the fix R-19 | passed: the same rows again. With the list of all transactions open, the wallet of the token was removed and added again. The last payment of 5.00 changed to a BCH row and back, and had no dollar value of the coins afterwards. Before the fix it did not change |
| — | iOS | — | not run: CashTokens are not in the iOS app |

## Payments on the test network

Run on 2027-01-01 with the same builds on the emulator, on chipnet, the test
network of Bitcoin Cash. The token is CAKET, a test token with 2 decimals,
category `c74dead39845f7ea372106e07df5828055f6e46e436c25e2950b6c6960f11caa`.
Wallet A starts with 1000.00 tokens, coins and an NFT, wallet B with coins, and
wallet C with nothing.

The first payment goes through the screens. The others are started by the test
through `SendTransactionServiceCashToken` and `SendTransactionServiceBtc`, the
services behind the confirmation screen.

| Step | Transaction | What the app showed |
|---|---|---|
| A sends 12.34 to B, through the screens | `b9f3fb52e33ec05d1b999c37489b3541ccc1abbd4b52772927b4b00c74272978` | A plain `q…` address is refused before the amount can be entered. The balance goes from 1000 to 987.66 |
| A sends 5.00 to C | `199e8f61f9fc8a47d4ca6bdcbc8839ac7a6f5760b9d9679c79e25c31118c3919` | The balance goes to 982.66. C shows the 5.00 before they are in a block |
| C sends its tokens back without coins for the fee | none | Refused with "The current BCH (Bitcoin Cash) balance is below the amount required". 5.01 is refused as more than the balance, 0.001 for its three decimals |
| A sends 0.00005 BCH to C | `ea7b7bf58d933ef38d0dc17ba25dc6962fac773c02414cdd4a534a0563cb62b2` | A row in the BCH wallet only |
| B sends all 12.34 back, its BCH wallet is not enabled | `30edf2bdf3e2bed63ab732da11c795e7f19de8deab91b1a892b249eabe7f48a8` | The balance goes to 0, the fee is paid from the coins of B |
| C sends all 5.00 back | `7a85db3eefbe96895397f3d5276e3c250a23db76be7e841529f410b87d46ac44` | The balance goes to 0 |

At the end wallet A holds 1000.00 tokens and its NFT again. Its history
has 29 rows, and each one equals what the chain says the transaction moved.

The kit in this run differs from the one in PR 725 in what makes a network:
port, magic number, seed nodes, checkpoint, no check of the difficulty, and the
lock time. Chipnet has blocks of one minute since November 2026 and counts a
lock height in units of ten minutes, so a payment with the plain height is
refused there as `bad-txns-nonfinal`. Mainnet gets the same rules on
2027-05-15. Until then the plain height is right. After that the kit needs both
the new difficulty rule and the new lock time for all of Bitcoin Cash, with or
without tokens. This change does not add them.

## Not verified

- **Approve, unlimited approve, internal transactions**: n/a, the chain has
  none of them.
- **Dust and a lookalike sender**: the spam filter of the app does not cover
  Bitcoin Cash, and this change does not add one. A token that was not added
  shows as the satoshis that came with it.
- **A second token with the same ticker**: not in these addresses. Two tokens
  are two wallets, because the category is part of the token type. A unit test
  covers a transaction with two tokens.
- **A node that does not look behind the token**: the kit finds payments through
  a filter that the node applies. On 2027-01-01 the mainnet nodes with BCHN 29.0
  to 29.2.1 and bchd 0.22.4 reported all payments of these vectors, and outputs
  that can only be found behind the token. One chipnet node with the software
  Rapids left out payments that name an address only beside tokens, so the run
  above did not use it. A wallet that syncs from such a node misses them.
- **Tokens received before the update**: see row 24 of the delta matrix. Not
  run in the app.
- **iOS**: CashTokens are not in the iOS app.
