# CashTokens: review

Review of the CashTokens change before the pull request, run on 2026-12-31 by
one second reader who had not written the code. It was not the `/chain-review`
skill with its four roles and a verifier for each finding. The author checked
every finding against the code before deciding on it.

- Reviewed: the app change on base `0bed4913c`, kit `3eee51bb` (PR 725),
  MarketKit `809ac90d`.
- The reader read code only. Builds, tests and the runs in
  [test-vectors.md](test-vectors.md) are the work of the author.
- The fixes below were made after the review and were not read a second time.

Paths: `CB` = `walletkit-chain-bitcoin/src/main/java/io/horizontalsystems/walletkit/`,
`WK` = `walletkit/src/main/java/io/horizontalsystems/walletkit/`.

## 1. Read and found right

- Payments in coins, coin control, fees and replacement leave out the outputs
  with tokens.
- A payment in tokens takes only outputs of its category without an NFT, and
  gives the rest back as token change. A zero amount, too few tokens and an
  address without token support are refused.
- Amounts with too many decimals are refused, the conversion is exact.
- Enabling and disabling wallets, switching and removing accounts, and a
  restart count right in the shared adapter, apart from R-5.
- The history skips and doubles no row, the paging loop ends, the fee is in
  BCH.
- Swap and private send are not offered for a CashToken.
- eCash refuses the token addresses, and the changed defaults leave Zcash as it
  was.
- The new text is there in all languages of the app.

## 2. Decision log

| ID | Finding | Severity | Decision | What was done | Where |
|---|---|---|---|---|---|
| R-1 | The page of an open transaction listened to the records of all wallets. For Bitcoin Cash that is the token row, so the page of a pending swap could change from the BCH amount to the token amount | Medium | fixed | The page listens with the token of its record | `WK/modules/transactionInfo/TransactionInfoService.kt` |
| R-2 | After a payment the token balance left out the change until the transaction was relayed, without the hint that the coin balance has | Low-Medium | fixed | The kit gives the token balance in the same parts as the coin balance, and the app shows the part that is not relayed yet | kit `ddb6e3de`, `CB/core/adapters/CashTokenAdapter.kt` |
| R-3 | The category in the answer of an indexer was not compared with the one asked for | Low-Medium | fixed | Another category is refused, and the second indexer is asked | `CB/modules/addtoken/AddCashTokenBlockchainService.kt` |
| R-3b | Missing decimals count as 0 without asking the second indexer | Low | rejected | The registry format says that a missing value is 0. Both indexers gave the same decimals for all 86 tokens that both know, and the user sees them before adding | n/a |
| R-4 | The vectors told to add a token to a watch account, which the app does not offer | Documentation | fixed | Row 25 and the vectors say how the runs are done | `design.md`, `test-vectors.md` |
| R-5 | Between finding a stopped adapter and removing it, a new one could take its place and be removed instead | Low | fixed | Removed by key and value | `CB/chain/bitcoin/BitcoinFamilyPlugin.kt` |
| R-6 | A token row showed the recipient as `q…`, which the app refuses for the next token payment | Low | fixed | Shown as `z…` or `r…` | `CB/core/adapters/CashTokenRecord.kt` |
| R-7 | A token on a wallet of derivation 0 was hidden there, and is in no token wallet | Low | fixed | Such a wallet shows it as the satoshis that came with it | `CB/core/adapters/BitcoinCashAdapter.kt` |
| R-8 | The BCH amount of a scanned link became the amount of the chosen token | Low | fixed | The link gives a token payment the address only | `WK/modules/sendtokenselect/SendTokenSelectPage.kt` |
| R-9 | A payment in coins that only gives tokens back as change was a token row with the amount 0 in "All" | Low | fixed | It is a row in coins | `CB/core/adapters/CashTokenTransfer.kt` |
| R-10 | The filters "Swap" and "Approve" read the whole history to find nothing | Low | fixed | They return at once, as before | `CB/core/adapters/BitcoinCashAdapter.kt` |
| R-11 | OpenCryptoPay finds a wallet by blockchain and ticker, so a CashToken with the ticker BCH could be taken for the coin | Low | rejected | OpenCryptoPay has no Bitcoin Cash payment in the app | `WK/modules/opencryptopay/` |
| R-12 | A cancelled token search could put its error over the result of the next one. Older than this change, but more likely with two indexers | Low | fixed | A cancelled search changes nothing | `WK/modules/addtoken/AddTokenViewModel.kt` |
| R-13 | No unit tests for the rows, the paging and the shared adapter | n/a | fixed | `BitcoinCashAdapterTest`. The plugin and `SendTransactionServiceCashToken` have no unit test of their own, the payments on the test network go through them | `walletkit-chain-bitcoin/src/test/` |

The automatic review of the pull request by CodeRabbit on 2027-01-01 found six
more in two passes. All of them were right and are fixed, each with a unit test.

| ID | Finding | Severity | Decision | What was done | Where |
|---|---|---|---|---|---|
| R-14 | In "All" the filter looked only at the row of the first token. Coins for tokens were missing under "Outgoing", and so was the token that was given in a trade of two tokens | Low | fixed | The filter chooses among everything the transaction moved | `CB/core/adapters/CashTokenRecord.kt` |
| R-15 | A token of the coin list counted as added, also without a wallet. Its satoshis were then in no row of the coin wallet | Low | fixed | Looked up in the wallets | `CB/core/adapters/BitcoinCashAdapter.kt` |
| R-16 | When others paid the same token in the same transaction, tokens that only came back as change were a payment to oneself | Low | fixed | Only own outputs count | `CB/core/adapters/CashTokenTransfer.kt` |
| R-17 | Token outputs of others raised the limit below which coins are not shown, so a small payment in coins could be hidden | Low | fixed | Only the outputs that the kit counts in the amount | `CB/core/adapters/CashTokenTransfer.kt` |
| R-18 | "Set Amount" was offered for a token, and the amount was not in the link | Low | fixed | Not offered for a CashToken | `WK/modules/receive/` |
| R-19 | After R-15 the rows depend on the wallets, but the open lists kept the rows they had read. A token that got a wallet stayed in BCH in "All" until the next transaction | Low | fixed | The lists of Bitcoin Cash are read again when the wallets change. A row whose coin changed is a new row, so it does not keep the value in dollars of the 1000 satoshis | `WK/modules/transactions/TransactionRecordRepository.kt`, `WK/modules/transactions/HistoryUpdate.kt` |

## 3. Paired platform

CashTokens are not in the iOS app, so no finding could be checked there. R-1 is
worth a look in both apps for every chain where one transaction has rows in two
wallets.

## 4. Not reviewed, and why

- What the two indexers answer, and the amounts on the chain in the vectors:
  the reader had no network access.
- The race of R-5 was followed in the code and not reproduced.
- Restoring a backup with a CashToken in it: the token is stored like any other
  enabled wallet, and no code of the backup changed. It was not run.
