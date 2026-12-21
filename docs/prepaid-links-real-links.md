# Prepaid links as tappable links

The app shares a prepaid link as a code (`zgift1…:<height>`), and its QR holds a link on the app's
own scheme. This page describes what it takes to share a tappable https link instead, and what each
part costs.

## How it works today

- `PrepaidLinkCode.toLink` turns a code into the ZIP 324 https form that the Zcash SDK's
  `GiftCard.parse` requires: `<prefix>#v=1&key=<zgift1…>&height=<birthday>`. The app uses
  `PrepaidLinkBuilder.SDK_PARSE_URL` (`https://unstoppable.money/prepaid`) as the prefix.
  `GiftCard.parse` needs https but does not check the host, so a stored link can use any host.
- The QR on `PrepaidLinkShareCode` holds `<DeeplinkScheme>://prepaid#<fragment>`
  (`PrepaidLinkCode.toAppLink`), using the build's `DeeplinkScheme`: `unstoppable` in release,
  `unstoppable-dev` in debug, other values in other build variants. The app already registers that scheme, so
  a phone camera that opens app-scheme links opens the app on Redeem. A camera that only opens
  http(s) shows it as text. Without the app, nothing opens unless another app claims the scheme (see
  Trade-offs).
- A QR opens only the build that made it: a debug `unstoppable-dev://` QR does nothing in the store
  app, and the reverse. Scanning it in the app's Redeem screen works in every build.
- The https URL is only used inside the app. Nobody sees it, because nothing answers at it: the app
  does not claim `/prepaid`, and the website has no page there.
- https prepaid links reach Redeem today only through the scanner or its Paste button, since no
  intent filter delivers them to the app; once `/prepaid` is claimed (step 1 below), App Links
  would deliver them too. `MainViewModel.handleDeepLink` asks every chain plugin, and
  `ZcashChainPlugin.isDeepLinkSupported` accepts any link `PrepaidLinkDetector.isPrepaidLink`
  recognises. The detector also accepts codes and other wallets' ZIP 324 links.
- The stored `PrepaidLinkRecord.link` holds the full link; the code is derived from it. Switching
  the share page to links therefore changes only what is shown, and old records still redeem. A link
  stored on the other build's host opens that build or the web page when tapped.

## What has to change

A tappable link needs two parts: the app claims the address, and a web page exists at it.

### In the app

A small change:

1. **Claim the path.** Add `<data android:pathPrefix="/prepaid" />` to the existing App Links intent
   filter in `app/src/main/AndroidManifest.xml`, the one with `autoVerify` that serves `/referral`.
   Its host is already set per build type by `manifestPlaceholders["appLinksHost"]` in
   `app/build.gradle.kts`: `dev.unstoppable.money` for the debug build type and the `ci` flavor,
   and `unstoppable.money` for the release build type, which wins over the flavor in `ciRelease`.
2. **Build links on the same host.** In `PrepaidLinkBuilder`, build links on
   `https://${App.appConfigProvider.appLinksHost}/prepaid` instead of the fixed `SDK_PARSE_URL`.
   `appLinksHost` is `BuildConfig.APP_LINKS_HOST` (see `AppConfigProvider`), and `PasskeyManager`
   already reads it the same way.
3. **Share the link.** On `PrepaidLinkSharePage`, show and share the link, and keep Copy code as a
   second option. In `PrepaidLinkShareCode`, put the https link in the QR in place of
   `PrepaidLinkCode.toAppLink`, so every camera opens it. The new button labels go in `values` and
   every translated locale in the same change. Redeem keeps accepting codes, app-scheme links (so
   QRs already shared keep working), these links and other wallets' links.
4. **Tests.** The builder uses the per-build host; the detector accepts `https://<host>/prepaid#…`
   and still rejects `/referral` links.
5. **On the phone.** `adb shell pm get-app-links <package>` shows the host as `verified`. Tap a link
   in a chat app with the app installed (opens Redeem) and without it (opens the web page).

### On the website

Only the owner of the domain can do this, and the site's source is not in a public repository.

1. **Verification.** `assetlinks/assetlinks.json` and `assetlinks/assetlinks-dev.json` in this repo
   list the app packages, and both domains serve matching files, so this part is already in place.
2. **A page at `/prepaid`** for people without the app, on `unstoppable.money` for release links and
   on `dev.unstoppable.money` for links from builds on that host. It says they received Zcash and links to the
   app stores. It must:
   - load no analytics or outside scripts;
   - never read or send the part after `#`, which holds the key;
   - clear the key from the address bar on load (`history.replaceState`), so it does not stay in
     browser history.

## Trade-offs

- A tap opens the app directly. The link should also work in other ZIP 324 wallets that accept links
  on any host; codes do not.
- Some in-app browsers do not hand App Links to apps, so the web page opens instead.
- Anyone who sees a link can spend it, the same as with a code.
- An app-scheme link is not verified: an app that claims the same scheme receives the key when a
  camera opens the QR. https App Links are verified, so the switch to https removes this.
