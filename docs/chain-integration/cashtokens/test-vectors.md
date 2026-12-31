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

"All" has four rows: one in BCH and three in MUSD.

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

To follow, before the pull request is marked ready.

## Payments on the test network

To follow, before the pull request is marked ready.

## Not verified

- **Approve, unlimited approve, internal transactions**: n/a, the chain has
  none of them.
- **Dust and a lookalike sender**: the spam filter of the app does not cover
  Bitcoin Cash, and this change does not add one. A token that was not added
  shows as the satoshis that came with it.
- **A second token with the same ticker**: not in these addresses. Two tokens
  are two wallets, because the category is part of the token type. A unit test
  covers a transaction with two tokens.
- **A tie of tokens in and out (to yourself)**: covered by a unit test only.
- **Tokens received before the update**: see row 24 of the delta matrix. Not
  run in the app.
- **iOS**: CashTokens are not in the iOS app.
