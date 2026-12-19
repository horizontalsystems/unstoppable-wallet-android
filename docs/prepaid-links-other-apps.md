# Prepaid links from other apps

Which links from other wallets the Redeem screen can redeem, and why Zillions links are only
recognized.

## Supported

Redeem passes these to the Zcash SDK (`GiftCard.parse` and `GiftCardRedeemer`):

| Format | Example | Made by |
|---|---|---|
| ZIP 324 | `https://<host>/#v=1&key=zgift1…&height=…` | Unstoppable, Zodl, any ZIP 324 wallet |
| Legacy payment links | `https://<host>/payment-links/open#v1=…` (also `v2=`, `v3=`) | Wallets from before ZIP 324 |
| Unstoppable codes | `zgift1…:<birthday>` with an optional message | Unstoppable |

Each of these holds a **seed**. The SDK turns that seed into a ZIP 32 wallet (account 0), syncs it
from the link's birthday, and sweeps it to the user's wallet.

A real Vizor link has been opened in Redeem this way.

They reach Redeem by scanning the QR code, tapping Paste in the scanner, or opening the link with
the app (see `PrepaidLinkDetector`).

## Zillions links: recognized, not redeemed

A Zillions claim link looks like:

```
https://app.zillions.money/claim#v=1&k=<base64url>&a=<ZEC>&s=<tree size>&n=main&t=<unix time>[&d=<message>]
```

Zillions' own code defines the format ([anoma/zillions](https://github.com/anoma/zillions)).

- **`k`** is 32 bytes that make a **raw Orchard spending key**, not a seed. The link's funds are one
  note at that key's default address, which has only an Orchard receiver.
- **`s`** is the size of the note commitment tree when the link was made, not a block height.
- **`a`** is the amount the sender stated, **`t`** the creation time and **`d`** an optional message.
  The link also holds the 10,000-zat fee its claim pays.

### Why the app cannot redeem them

1. **The SDK can't parse them.** `GiftCard.parse` reads only the formats above, so a Zillions link
   is not a gift card to the SDK.
2. **The SDK can't spend from a bare key.** It signs only with a `UnifiedSpendingKey` derived
   from a seed. An Orchard key on its own can't be turned into one, and no seed can be recovered
   from it.
3. **Doing it in the app would mean new native crypto code.** The SDK can watch an account
   imported from a viewing key (`importAccountByUfvk`), and it can build and prove a spend for an
   outside signer (`createPcztFromProposal`, `addProofsToPczt`, `createTransactionFromPczt`). The
   app would still have to:
   - derive the viewing key from the raw key (Pallas curve arithmetic);
   - make the RedPallas spend authorization signature and write it into the PCZT.

   Neither can be done in Kotlin with the libraries the app has. That means a native library built
   on the same `orchard` and `pczt` crates the SDK uses, whose versions must match the SDK's fork
   exactly, plus wallet signing code that needs its own security review.

### What the app does instead

Redeem recognizes a Zillions link and does not try to parse it. It:

- explains that only Zillions can redeem it;
- offers **Open in Zillions**, which opens the link in the browser (the key after `#` is never
  sent to a server);
- offers **Copy my address**: the user's Zcash address, to paste into Zillions as the claim
  destination.

The link stays in memory only, like every other prepaid link (`PrepaidLinkRedeemRequests`), and is
never logged.

### Limitations

- **No in-app claim.** The user leaves the app, and Zillions does the claim.
- **Nothing is checked before the user leaves.** The app shows neither the amount nor whether the
  link was already claimed, because it can't scan the link's wallet.
- **Only the exact form above is recognized.** That means `https`, the `app.zillions.money` host,
  the `/claim` path and a `k=` parameter. Any other host or format is treated as not a link.
- **The link ends up in browser history.** Open in Zillions hands the whole link to the browser, so
  its key is kept in the history, and browser sync can carry it to other devices. Anyone who finds
  it there can claim the funds until the link is claimed.
- **No receipt.** A Zillions claim doesn't appear in the Received tab, because the app doesn't do
  the claim.

### What full support would take

A Zillions claim is one Ironwood spend of the link's note and one output to the claimer, less a
fixed 10,000-zat fee, signed with the link key and proved. Doing it in the app takes:

1. **A small native library** (Rust, built for Android with the NDK) on the same `zakura-*` crates.
   It would derive the link's viewing key, trial-decrypt Ironwood actions, build the note's witness,
   and build, sign and prove the claim. Zillions is GPL-3.0, so it must be written from the crates'
   APIs, not copied.
2. **Chain data from the app's lightwalletd client:**
   - `getBlockRange` for the compact Ironwood actions, nullifiers and tree sizes;
   - `getTreeState` for the tree at the funding block;
   - `submitTransaction` to broadcast.
3. **The existing Redeem screen**, receipts and View transaction, unchanged.
4. **A security review** of the native signing code.
