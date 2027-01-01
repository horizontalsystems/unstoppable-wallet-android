# CashTokens on Bitcoin Cash

Bitcoin Cash is already in the app. This file covers one addition to it:
CashTokens, the tokens that are part of the Bitcoin Cash consensus rules since
May 2023. The app can add a token, receive it, show its balance and history,
and send it. NFTs are left out.

App branch `cashtokens`. Kit: PR 724 (addresses) and PR 725 (tokens) of
`bitcoin-kit-android`. MarketKit: branch `cashtokens`. Paths below are relative
to `walletkit-chain-bitcoin/src/main/java/io/horizontalsystems/walletkit/`
unless they start with `kit:` (`bitcoincore/src/main/kotlin/io/horizontalsystems/bitcoincore/`
of the kit) or `walletkit/`
(`walletkit/src/main/java/io/horizontalsystems/walletkit/`).

## What the chain does

- A token lives **in an output**, beside its satoshis. The token category is a
  32 byte id, the amount a whole number up to 2^63 − 1. An output holds tokens
  of one category at most, and may hold an NFT of the same category too.
- Tokens are **spent like coins**: by the key of the output, with the same
  signature. A signature covers the tokens of the input. Tokens of a spent
  input that no output takes are burned.
- Every output needs some satoshis to be relayed, with tokens a few more than
  without. The kit gives 1000, as other wallets do. They go to the recipient
  together with the tokens.
- **Addresses** have two more types, "token aware" P2PKH (`z…`) and P2SH
  (`r…`). They hold the same hash as `q…` and `p…`, and say that the wallet of
  the recipient sees tokens. Nothing on the chain enforces them.
- Name, symbol and decimals are **not on the chain**. The issuer publishes
  them in a registry file (BCMR), and commits to it on the chain.

## Analogs

- Everything about addresses, outputs, signing, fee rate and sync: Bitcoin
  Cash in the app.
- A token with its own wallet and a fee in the coin: NEAR
  (`NearTokenAdapter`, `SendTransactionServiceNear`). The difference is that a
  NEAR token has its own balance on the chain, and here the coin and all tokens
  are in one set of outputs.

## Delta matrix

| # | Area | Analog does | CashTokens do | Why | Checklist | file:line |
|---|---|---|---|---|---|---|
| 1 | Token type | NEAR: `nep141:<contract>` | `cashtoken:<category>` | Not `bitcoin-cash:<category>`: the coin list already has that type for an SLP token, whose id has the same 64 digits | HIST-7 | MarketKit `TokenType.CashToken` |
| 2 | Adapter | Bitcoin Cash: one adapter and one kit per wallet | One adapter for the coin and all tokens of an account. It runs from the first start to the last stop | Two kits on the same database would choose the same outputs twice | TX-6 | `core/adapters/BitcoinCashAdapter.kt:52`, `chain/bitcoin/BitcoinFamilyPlugin.kt:308` |
| 3 | Account without the coin enabled | NEAR: own kit wrapper | The token wallet creates the Bitcoin Cash adapter by itself, for the default derivation (145) | A token has no derivation of its own to choose | ACC-3 | `chain/bitcoin/BitcoinFamilyPlugin.kt:310` |
| 4 | Recipient address | Bitcoin Cash: `q…`, `p…`, legacy | Only `z…` and `r…`. Any other address is refused with a text that says what to ask for | Tokens sent to a wallet that does not see them look lost, and may be burned by it | ADDR-3, ADDR-4 | `modules/send/address/CashTokenAddressValidator.kt:14` |
| 5 | Coins to `z…` and `r…` | n/a | Accepted | The address holds the same hash. Other wallets show it as their receive address | ADDR-3 | kit PR 724 |
| 6 | `z…` and `r…` on eCash | n/a | Refused | eCash uses the same address format and has no such types | ADDR-1 | `modules/address/BitcoinAddressHandlers.kt:56`, `modules/send/address/BitcoinAddressValidator.kt:60` |
| 7 | Receive address | Bitcoin Cash: `q…` | The same address as `z…`, in the token wallet only | A sender with row 4 needs it. The coin wallet keeps the address that every wallet accepts | ADDR-3 | `core/adapters/CashTokenAdapter.kt:44` |
| 8 | Amount in a payment link | Bitcoin Cash: `?amount=` | Left out of a link that the app makes, so the receive page offers no "Set Amount" for a token, and not taken from a scanned one | The amount in such a link is BCH | AMT-3 | `walletkit/modules/receive/viewmodels/AddressUriService.kt:20`, `walletkit/modules/sendtokenselect/SendTokenSelectPage.kt:36` |
| 9 | Amounts | `BigDecimal` in the app, satoshis as `Long` in the kit | The same, with the decimals of the token. The conversion is exact and throws instead of rounding | A payment has to be the amount that was confirmed | AMT-1, TX-7 | `core/adapters/CashTokenAdapter.kt:64` |
| 10 | Amount with too many decimals | NEAR: refused with an error | The same check and the same text | Same as analog | AMT-2 | `modules/multiswap/sendtransaction/SendTransactionServiceCashToken.kt:54` |
| 11 | Decimals | NEAR: from the contract | From the registry of the issuer, 0 to 18, a missing value is 0 as the format says. Anything else: the token cannot be added | The chain does not know them. The user sees them before the token is added | AMT-4 | `modules/addtoken/AddCashTokenBlockchainService.kt:68` |
| 12 | Name and symbol | NEAR: from the contract | From the registry, cut to 64 characters. It is read through the indexer of Paytaca, or the one of Cauldron when Paytaca fails or answers with another category | The app would have to follow the chain of registry updates for every token to do this alone | HIST-6, HIST-7 | `modules/addtoken/AddCashTokenBlockchainService.kt:62` |
| 13 | Balance | Bitcoin Cash: spendable outputs | The same parts for the tokens: spendable, locked, not relayed yet. Tokens beside an NFT are not counted | The kit does not spend them, because the NFT would go with them | NET-1 | `core/adapters/CashTokenAdapter.kt:34`, `kit:managers/UnspentOutputProvider.kt` |
| 14 | Coin balance | All outputs | Without the outputs that hold tokens | A payment in coins must not burn tokens | TX-3 | `kit:managers/UnspentOutputProvider.kt` |
| 15 | History row | One row per transaction, amount in BCH | One row. In the token wallet with the token amount, in "All" as the token, in the coin wallet only when more than the 1000 satoshis of each token output that the amount counts moved | The satoshis beside a token are not a payment | HIST-1, HIST-2, HIST-3 | `core/adapters/CashTokenRecord.kt:16`, `core/adapters/CashTokenTransfer.kt:47` |
| 16 | Type of the row | From the kit, by coins | From the token amounts of the own inputs and outputs. Tokens that only come back as change make no row. The filters "Incoming" and "Outgoing" look at the finished row. In "All" they take the first row that matches, the tokens before the coins | A payment in tokens can go one way while the coins go the other | HIST-1 | `core/adapters/CashTokenTransfer.kt:24`, `core/adapters/CashTokenRecord.kt:42` |
| 17 | Token that was not added, or that came to a wallet of the other derivation (0) | NEAR: name and decimals read from the contract | A row in BCH with the satoshis that came with it. When the token gets a wallet or loses it, the open lists change at once | They are real coins, and nobody can make the wallet show a name that the user did not add. Added means that the token has a wallet, a token of the coin list alone does not count. The token wallet follows derivation 145 only | HIST-6 | `core/adapters/CashTokenRecord.kt:28`, `core/adapters/BitcoinCashAdapter.kt:152`, `walletkit/modules/transactions/TransactionRecordRepository.kt:304` |
| 18 | Fee | Bitcoin Cash: in BCH, part of the coin | In BCH, shown in its own row. Without enough BCH the page says so and does not send | A wallet with tokens only cannot pay the fee | TX-1, TX-3 | `modules/multiswap/sendtransaction/SendTransactionServiceCashToken.kt:118` |
| 19 | What is signed | The kit builds the transaction again when the user confirms | The same, with the fee rate that was shown | Same as analog. The fee can differ from the shown one when an output came or went in between | TX-1 | `modules/multiswap/sendtransaction/SendTransactionServiceCashToken.kt:81` |
| 20 | Chain in the signature | `SIGHASH_FORKID` | The same, and the token of the input is in the signed data, as the CashTokens rules ask | Without it the signature is not valid | TX-2 | kit PR 725 |
| 21 | Lost answer | The kit stores the transaction before it is sent to the peers, and sends the same bytes again | The same path | Same as analog | TX-4, TX-5 | kit, unchanged |
| 22 | Send settings, memo, timelock, speed up, cancel | Offered for coins | Not offered for tokens | The kit chooses the outputs of a token payment. Each of these would need its own rule for the tokens | n/a | `chain/bitcoin/BitcoinFamilyPlugin.kt:339` |
| 23 | Restore | Addresses through Blockchair, blocks from peers | The same. Blockchair lists an output with tokens under the plain `q…` address | Checked with a transaction on mainnet, see test-vectors.md | NET-1 | kit, unchanged |
| 24 | Tokens received before this version | n/a | Not shown until the account is synced again (another restore source in the blockchain settings, or restoring the account) | The kit stored these outputs as unknown scripts | NET-1 | n/a |
| 25 | Watch accounts | No send. NEAR tokens cannot be added either | Same as analog: "Add token" is there for seed phrases only | Same as analog | ACC-1 | `walletkit/entities/Account.kt:464` |
| 26 | Backup, deletion | Token id with name and decimals, database of the kit | The same: a token is an enabled wallet like others, and has no data of its own | Same as analog | ACC-2, ACC-3 | `walletkit/`, unchanged |
| 27 | Swap, private send | Bitcoin Cash as coin only | Same as analog | No provider lists a CashToken | ACC-4 | `walletkit/`, unchanged |
| 28 | WalletConnect | Not for Bitcoin Cash | Same as analog | n/a | ACC-5 | n/a |
| 29 | Paging | One page of the kit is one page of the list | Pages are read until the list is full or the kit has no more | A page of the kit can hold no row for this wallet | NET-2 | `core/adapters/BitcoinCashAdapter.kt:77` |
| 30 | Approves | n/a | n/a | The chain has none | HIST-5 | n/a |
| 31 | iOS | n/a | Not in the iOS app or in BitcoinKit.Swift | To be handed over with this file. The addresses do not change: `z…` is another form of `q…` | PAR-1, PAR-2 | n/a |

## Decisions a reviewer should question

- Row 12: the name and the decimals of a new token are what the indexer says.
  A wrong answer changes how an amount is shown, not what is on the chain, and
  the user sees the decimals before the token is added. The app does not check
  the hash that the issuer put on the chain. On 2026-12-31 both indexers gave
  the same name, symbol and decimals for every one of 86 traded tokens that
  both of them know, and MUSD and PUSD matched the file behind that hash.
- Row 15: a swap can move a lot of BCH, and "All" still shows only its token
  row. The BCH side is in the coin wallet, and in "All" under the filter that
  only the BCH side matches. Two rows would break HIST-1.
- Row 4: some wallets do see tokens and still show `q…`. Their users have to
  look for the other address.
- Row 24: the app does not start the new sync by itself.
- Tokens are not found by themselves. The user adds them by category, or picks
  them from the coin list once the server has CashTokens in it.

The vectors are in [test-vectors.md](test-vectors.md), the review is in
[review.md](review.md).
