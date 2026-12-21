# THORChain: bonding history test vectors

These vectors check what the RUNE wallet shows for node bonding: a bond, an
unbond, a whitelist request sent to RUNEBond, and the Bonding page of an
address that holds a bond. They do not cover the rest of THORChain history
(swaps, TCY, liquidity), which this change did not touch.

Addresses are third-party and live; add them as watch accounts. Chain
snapshot: 2026-12-21 12:00 UTC. Transactions newer than the snapshot are not
part of the vector. Times are UTC; the app shows local time, so dates may
shift.

Opening the Bonding page of a watch account sends its address to RUNEBond.

## Mechanics under test

| On the chain | What the wallet must show | Where in code |
|---|---|---|
| `MsgDeposit` with memo `BOND:<node>` and RUNE | One row "Bonded", the amount unsigned and neutral: the RUNE stays the wallet's | `ThorchainTransactionConverter.bondRecord` |
| `MsgDeposit` of zero RUNE with memo `UNBOND:<node>:<amount>` | One row "Unbonded" with the amount the chain returned, not the amount in the memo (`0` means everything) | `ThorchainTransactionConverter.bondRecord` |
| `UNBOND:<node>:<amount>:<provider>` sent by the node operator for another provider | A row for the operator's own action that does not present the provider's RUNE as the operator's | `BondMemo.parse` (kit), `ThorchainTransactionConverter.bondRecord` |
| `MsgSend` of 0.1 RUNE to `thor1xazg…jlaap9` with memo `TB:WHT:<node>:<sender>:<amount>` | One outgoing row of 0.1 RUNE titled "Whitelist request" | `ThorchainTransactionConverter`, `RunebondMemo` |
| A `MsgSend` whose memo starts with `BOND:` | An ordinary send; a memo alone does not make a bond | `ThorchainTransactionConverter.isBondAction` |
| Bond held on a node | "Bonded" row on the token page, counted in the total; on the Bonding page the node, its status, the bond and the next reward | `ThorchainBondedCell`, `ThorchainBondsViewModel` |

Criteria for every address:

1. No hash appears twice in the coin wallet, in "All", or under the
   incoming and outgoing filters.
2. Amounts are at the right scale (8 decimals).
3. Fake tokens with a real ticker never mix with the real one and are not
   shown as a normal incoming.

## Address 1 — whitelist request, then a bond to the node that approved it

`thor1e2pdg86x6c7nl2d8utqcddar94csk90u6yyjyr` · 18 actions in Midgard · 10
expected in the RUNE wallet

| UTC | Hash | On chain | In RUNE wallet | Why |
|---|---|---|---|---|
| 2026-12-21 10:23 | `15760A0F…7F94` | `BOND:thor13670…qrcxw`, 1,700 RUNE | Bonded · 1,700 | The wallet's own bond |
| 2026-12-20 15:16 | `237B8325…9B4A` | send 0.1 RUNE to RUNEBond, `TB:WHT:thor13670…qrcxw:<self>:170000000000` | Whitelist request · −0.1 | Sent by this wallet to RUNEBond's address with its own address as provider |
| 2026-12-09 23:27 | `62D81E18…4A0C` | swap TCY to RUNE | incoming +1,590 | Not under test |
| 2026-12-06 21:30 | `9BC09C95…457A` | swap RUNE to TCY | outgoing −1,600 | Not under test |
| 2026-12-06 14:14 | `6501B2D6…EE22` | swap TCY to RUNE | incoming +1,581 | Not under test |
| 2026-12-05 02:29 | `76100591…2E9F` | swap RUNE to TCY | outgoing −1,585 | Not under test |
| 2026-12-03 14:40 | `DA4D1749…BA2A` | swap TCY to RUNE | incoming +1,462 | Not under test |
| 2026-11-26 04:48 | `7CCA7F95…DDB6` | swap RUNE to TCY | outgoing −1,478 | Not under test |
| 2025-05-08 08:12 | `D604ADC2…7BCF` | send 0.01 RUNE to itself | To yourself · 0.01 | Not under test |
| 2025-05-08 08:06 | `99CBDC9F…8355` | incoming 113.88 RUNE | +113.8 | Not under test |

Token page: total 1,713.6461 RUNE; "Bonded 1,700 RUNE".
Bonding page: Bonded 1,700 RUNE; one node, named "RUNEBond", Active, 1,700
RUNE. "Find a Node" is offered; no bond, unbond or request
action is (watch account). No pending request: RUNEBond reports
the request as bonded.

| Run | Platform | Build | Result |
|---|---|---|---|
| 2026-12-21 | Android | `dbbf60262`, kit `1edaeab` | passed: the ten rows, token page and Bonding page as above. "All" and the filters: not run |
| | iOS | | not run: bonding is not in the iOS app |

## Address 2 — a node operator unbonding other providers

`thor1szt0v993la56rv2q05shjpur8pkjhgnnrdn8ln` · 58 actions in Midgard · the
13 below are under test

| UTC | Hash | On chain | In RUNE wallet | Why |
|---|---|---|---|---|
| 2026-12-18 17:11 | `B0717583FA…` | `UNBOND:thor19uyg…j5s5h:0:thor12mpn…0346`; chain returned 0.06774236 RUNE to that provider | The operator's action, without the provider's RUNE shown as this wallet's | The RUNE went to the provider named in the memo |
| 2026-12-18 16:27 to 17:07 | ten more, `1146D100…` to `4C36C5D0…` | the same memo form for ten other providers, 0.00832283 to 313,459.0381 RUNE | as above | as above |
| 2026-12-18 16:21 | `458B33C1…` | Midgard type `unknown`, 317,100.7756 RUNE out of the bond module (the operator's own bond returned when the node left) | Not under test | THORChain history shows no row for `unknown` actions; not part of this change |
| 2026-01-27 16:42 | `2495C12C…` | `BOND:thor19uyg…j5s5h:thor1m24n…jhx6:500`, 1 RUNE | Bonded · 1 | The operator's own RUNE, bonded while whitelisting a provider |
| 2025-10-29 19:39 | `043E3905…` | `BOND:thor19uyg…j5s5h:thor1a8wj…rh83:0`, 1 RUNE | Bonded · 1 | as above |

| Run | Platform | Build | Result |
|---|---|---|---|
| 2026-12-21 | Android | `dbbf60262`, kit `1edaeab` | failed: the eleven operator unbonds show as "Unbonded" with the provider's amount (0.06774 … 313K RUNE), the same as an unbond of the wallet's own bond. The two bonds: passed |
| 2026-12-21 | Android | `c2257e464`, kit `7c93c9f` | passed: each of the eleven rows reads "to <provider>" with the amount unsigned; the details of `B0717583FA…` show Unbond, 0.06774236 RUNE and "To thor12mpn…0346". The two bonds: passed. Not re-read: the rows below the first three |
| | iOS | | not run: bonding is not in the iOS app |

## Not verified

- An unbond of the wallet's own bond with `0` in the memo. The only recent
  ones on chain were made by the developer's own test wallet, which is not a
  third-party address and is not listed here. On that wallet they show as
  "Unbonded" with the returned amount (3 RUNE and 1 RUNE).
- A bond that THORNode refused (the sender is not a bond provider of the
  node). None was found in the last 200 refunds or 50 bonds in Midgard.
  Covered only by `ThorchainBondTransactionConverterTest`.
- An unbond refused because the node is active: the app does not let one be
  sent, and none was found on chain.
- A provider whose bond was returned by the operator (the other side of
  Address 2). Midgard does not list that unbond under the provider's address
  (checked for `thor1rkpu…5e03`, tx `9B834CC2…`), so the RUNE arrives with no
  history row. This is how THORChain history works in the app today.
- "All" and the incoming and outgoing filters, on both addresses.
- Address poisoning. Address 2 has 0.001 RUNE incoming sends from addresses
  that imitate one it paid (`thor1y…uqqlhv` against `thor1y…fdqlhv`). The
  app shows them as normal incoming rows. This is THORChain history as it
  was before this change (HIST-6); it is recorded here, not fixed.
- Pending request, rejected request and expiry on the Bonding page: they
  need an address whose request is in that state on the day of the run.
