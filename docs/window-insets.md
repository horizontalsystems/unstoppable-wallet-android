# Window insets: inventory of solutions

The app draws edge to edge: its window covers the area behind the status bar
and the system navigation bar, and the keyboard opens over it. Each screen
part that must stay clear of those areas needs padding from somewhere.

That padding used to be added in about 50 places, by shared components and by
single screens, each solving a local problem. This file lists every one of
them: what it did, why it was added, and where it was used. They are removed
from the code on this branch so that each can be judged again and added back
in a small number of shared places.

Paths are relative to
`walletkit/src/main/java/io/horizontalsystems/walletkit/` unless a module is
named.

## What is still in place

What the platform and the libraries do by themselves, and one app-wide rule
that lives in a single place.

| What | Where | Effect |
|---|---|---|
| `enableEdgeToEdge()` | `core/BaseActivity.kt` | The window covers both system bars. |
| `isNavigationBarContrastEnforced = false` | `core/BaseActivity.kt` | Android draws no scrim behind the three-button bar. |
| Material 3 `Scaffold` defaults | `modules/main/MainPage.kt` | The main tabs' content is padded for the status bar and the tab bar. `consumeWindowInsets(barPadding)` there adds nothing by itself. |
| `activity.currentFocus?.hideKeyboard(activity)` | `modules/nav3/Nav3.kt` | The keyboard closes whenever the top page or the lock state changes. One place for the whole app. |

## Solutions that were removed

### 1. The scaffold keeps all content above the navigation bar

- **Code:** `.windowInsetsPadding(WindowInsets.navigationBars)` on the content
  box of `HSScaffold` (`uiv3/components/HSScaffold.kt`).
- **Why:** commit `cc8d8a3a5` (2026-01-27, "Fix bottom padding"). One line
  protects every screen: nothing can end up under the handle or the buttons.
- **Where:** every screen built on `HSScaffold`, about 150 call sites.
- **Side effect:** the page background (`tyler`) shows in the bar area. On a
  screen whose content is a `lawrence` list or cards, that is a visible strip
  of another colour, short with gesture navigation and tall with three
  buttons. Lists cannot scroll behind the bar.
- **Note:** `windowInsetsPadding` consumes the inset, so every
  `navigationBarsPadding()` further down (solutions 2 and 3) added nothing
  while this line was present.

### 2. The pinned button container pads itself

- **Code:** `.navigationBarsPadding()` on `ButtonsGroupWithShade`
  (`modules/evmfee/SharedComposables.kt`).
- **Why:** commit `d4749bb42` (2025-03-12, "Add navigation bar padding to
  multiple screens"), before the scaffold padded anything.
- **Where:** 46 usages of the container: confirm screens, send confirmation,
  settings forms.
- **Note:** buttons placed by hand, such as Next in `SendV2Screen`, do not use
  the container and relied on solution 1 alone.

### 3. A screen pads its own list or column

- **Code:** `.navigationBarsPadding()` on the screen's `Column` or
  `LazyColumn`, inside `HSScaffold`.
- **Why:** added while the screens moved to `HSScaffold` (commits `7d9281073`
  and `608413107`, October 2025), when the scaffold did not pad yet. Redundant
  since solution 1.
- **Where:**
  - Settings: `basecurrency/BaseCurrencySettingsPage`,
    `settings/appearance/AppearancePage`, `settings/appstatus/AppStatusScreen`,
    `settings/donate/DonateAddressesPage`, `settings/donate/WhyDonatePage`,
    `settings/faq/FaqPage`, `settings/language/LanguageSettingsPage`,
    `settings/privacy/PrivacySettingsPage`
  - Market: `market/earn/vault/VaultPage`,
    `market/filtersresult/MarketFiltersResultsPage`,
    `market/metricspage/MetricsPage`, `market/platform/MarketPlatformPage`,
    `market/sector/MarketSectorPage`, `market/tvl/TvlPage`
  - `manageaccounts/ManageAccountsPage`

### 4. A bottom bar slot pads for all system bars

- **Code:** `.height(62.dp).systemBarsPadding()` on the box passed to
  `HSScaffold`'s `bottomBar`.
- **Why:** keeps the bar's row above the navigation bar. The fixed height is
  set before the padding, so the row shrinks by the bar's height.
- **Where:** `walletkit-chain-bitcoin`
  `modules/send/bitcoin/utxoexpert/UtxoExpertModeScreen`,
  `walletkit-chain-monero`
  `modules/send/monero/utxoexpert/MoneroUtxoExpertModeScreen`.

### 5. The floating search bar pads for the keyboard and the system bars

- **Code:** `.imePadding().systemBarsPadding()` on the row of
  `BottomSearchBar` (`uiv3/components/bottom/BottomSearchBar.kt`).
- **Why:** the bar floats at the bottom edge and rises with the keyboard
  (commits `996a63fa1`, `24ca39f37`, September 2025).
- **Where:** every screen with the floating search bar.

### 6. The bottom sheet pads its content

- **Code:** `.navigationBarsPadding()` on the sheet content
  (`uiv3/components/bottomsheet/BottomSheet.kt`).
- **Why:** a sheet opens in its own window, outside any scaffold (commit
  `67960cebe`, 2026-09-07).
- **Where:** all bottom sheets shown through the shared sheet.

### 7. The main tab bar extends its colour under the navigation bar

- **Code:** `.background(blade).windowInsetsPadding(WindowInsets.navigationBars)`
  on the tab bar column (`modules/main/MainPage.kt`). The background comes
  first, so the colour fills the bar area and the tabs stay above it.
- **Why:** commit `430c90817` (2026-01-23, "Fix bottom navigation layout when
  system buttons navigation is used").
- **Where:** the main tabs.
- **Note:** this is the pattern to copy for any bottom-anchored surface: paint
  first, pad second.

### 8. A full-screen page without the scaffold pads both bars

- **Code:** `.windowInsetsPadding(WindowInsets.statusBars)` and
  `.windowInsetsPadding(WindowInsets.navigationBars)`, or `statusBarsPadding()`
  and `navigationBarsPadding()`, on the content while the background fills the
  screen.
- **Why:** these pages draw a glow or their own top area and so do not use
  `HSScaffold`.
- **Where:** `pin/ui/PinScreen`, `usersubscription/ui/UiElements` (Premium).
  `markdown/MarkdownPage` and `releasenotes/ReleaseNotesPage` had the same
  modifiers although they are on `HSScaffold`, where they added nothing.

### 9. The welcome screen keeps a minimum space at the bottom

- **Code:**
  `.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets(bottom = MinBottomSpace)))`
  with `MinBottomSpace = 34.dp` (`modules/welcome/WelcomeScreen.kt`). `union`
  takes the larger value: 34 dp with gesture navigation, the bar's height with
  three buttons.
- **Why:** commit `81cc5e967` (2026-11-27). The design leaves 34 dp under the
  consent line; the gesture bar alone is shorter than that.
- **Also removed there:** the status bar padding, and the status bar height in
  the calculation that centres the title on the whole screen.
- **Note:** "at least N dp, or the bar's height" suits every pinned button,
  not only this screen.

### 10. The top bar pads for the status bar

- **Code:** `windowInsets: WindowInsets = TopAppBarDefaults.windowInsets`
  applied with `.windowInsetsPadding(windowInsets)` in `AppBar`
  (`ui/compose/components/AppBar.kt`).
- **Why:** commit `3c2012c99` (2025-01-15, "Fix statusbar content overlap for
  Android 15").
- **Where:** every screen with the shared top bar, `HSScaffold` included.

### 11. A screen shrinks above the keyboard

- **Code:** a `Column` wrapping the screen content with
  `Modifier.windowInsetsPadding(WindowInsets.ime)`, so the pinned button stays
  above the keyboard.
- **Where:** `createaccount/CreateAccountPasskeyPage`,
  `createaccount/CreateAccountStandardPage`,
  `enteraddress/EnterAddressScreen`,
  `restoreaccount/restoremnemonic/RestorePhraseScreen`,
  `restoreaccount/restoreprivatekey/RestorePrivateKeyScreen`,
  `restorelocal/RestoreLocalPage`.
- **Same idea without a button:** `manageaccount/ManageAccountPage`
  (`imePadding()` on the box around the scrolling form) and
  `ScreenMessageWithAction` in `ui/compose/components/CoinListComponents`
  (on its scrolling column, so the centred message stays in the visible
  part).

### 12. A searchable list ends above the keyboard

- **Code:** `.imePadding()` on the `LazyColumn` or its container, so the last
  results can be scrolled into view while the keyboard is open.
- **Where:** `market/search/MarketSearchPage`,
  `tokenselect/TokenSelectScreen`, `roi/RoiSelectCoinsPage`,
  `multiswap/SelectSwapCoinDialogScreen`, `manageaccounts/ManageAccountsPage`,
  `opencryptopay/OpenCryptoPayScreen`.

### 13. A row with an input rises with the keyboard

- **Code:** `.imePadding()` on a single row or sheet body.
- **Where:** `contacts/screen/ContactsScreen`,
  `multiswap/RiskLevelInfoSheet`.

### 14. Folder tab content follows the keyboard up, but not down

- **Code:** `rememberTabContentImeInsets(leaving)` in
  `uiv3/components/HiddenWithKeyboard.kt` (file deleted), applied with
  `.windowInsetsPadding(keyboardInsets)` on the tab's content. It is a custom
  `WindowInsets` whose bottom is the smaller of `WindowInsets.ime` and
  `WindowInsets.imeAnimationTarget`: it rises with an opening keyboard and
  drops to zero the moment the keyboard starts to close. For the tab being
  left (`leaving`), it keeps its last value.
- **Why:** commit `32c8baa53` (2026-12-03, "Animate content between folder
  tabs"). Switching tabs closes the keyboard while the content cross-fades;
  content that followed the keyboard down would slide by itself during the
  switch.
- **Where:** `modules/multiswap/SwapPage.kt` (each swap tab),
  `modules/send/v2/SendV2Screen.kt` (each send tab, CrossPay included).

### 15. A notice above the action button gives its place to the keyboard

- **Code:** `HiddenWithKeyboard(keyboardInsets) { … }` from the same file: the
  content is composed only while the inset from solution 14 is zero. A second
  overload without arguments used `WindowInsets.isImeVisible` and had no
  callers.
- **Why:** commit `7e02fd093` (2026-12-01, "Pin Swap and Send notices above
  the action button"). With the keyboard open there is too little room for
  the input, the notice and the button together.
- **Where:** the Swap notices (`SwapNotices` in `SwapPage`), the Private Send
  note in `SendV2Screen`, the CrossPay note in
  `modules/crosspay/CrossPayTab.kt`.

### 16. Swap waits for the keyboard to close before navigating

- **Code:** `navigateAfterKeyboardClosed` in `SwapPage`: clears focus, then
  waits up to 500 ms for `WindowInsets.ime` to reach zero before running the
  navigation.
- **Why:** commit `45d8ac123` (2026-06-04, "Fix hovered action button on
  return back to swap"). Leaving while the keyboard was still open left the
  action button at the keyboard's height when the user came back.
- **Where:** opening the token selectors and the provider list from Swap. Now
  `clearFocusAndNavigate`: focus is cleared and the navigation runs at once.

### 17. Scrolled content ends with a spacer as tall as the floating action button

- **Code:** the button column lies over the scrolled content
  (`Box` + `Alignment.BottomCenter`), reports its height with
  `.onSizeChanged { actionButtonHeight = it.height }`, and the content ends
  with `VSpacer(height = with(density) { actionButtonHeight.toDp() })`.
- **Why:** commits `e2eac6b05` (2026-11-30, "Explain "$ n/a" on tap and float
  the swap button") and `93a3a926c` (2026-12-03, "Keep Send form content clear
  of the action button"). The button's container has no background, so the
  content shows around it; without the spacer the last of the content cannot
  be scrolled out from under the button.
- **Where:** `SwapPage`, `SendV2Screen`, `CrossPayTab`. The button still
  floats over the content; only the spacer and the measuring are gone.

### 18. A focused field scrolls to above the floating action button

- **Code:** `BringIntoViewAboveBottomOverlay(coveredHeight = { actionButtonHeight })`
  around the scrolled column. It provided a `BringIntoViewSpec`
  (`CoveredBottomBringIntoViewSpec`) that subtracts the covered height from
  the container's size, so a focused field comes to rest above the button
  instead of behind it.
- **Why:** commit `93a3a926c` (2026-12-03). The scroll container reaches under
  the button, so the default placement leaves the caret hidden.
- **Where:** `SendV2Screen`, `CrossPayTab`. The file
  `modules/send/v2/CoveredBottomBringIntoViewSpec.kt` and its unit test are
  deleted.

### 19. The keyboard is closed by hand before an action

- **Code:** `LocalSoftwareKeyboardController.current?.hide()` before a
  navigation or a state change, in two places followed by `delay(300)` to let
  the keyboard leave first.
- **Why:** the next screen, sheet or tab would otherwise open with the
  keyboard still up, or the screen would be laid out at the keyboard's height
  on return.
- **Where:** `SendV2Screen` (tab switch, risky address confirmation, action
  button), `CrossPayTab` (pay-with row, risky address confirmation, action
  button), `RestoreLocalPage` (before opening coin selection and backup
  items, with the delay), `RestoreBirthdayHeightScreen` (before closing with a
  result), `BottomSearchBar` (search closed or cancelled).
  `focusManager.clearFocus()` beside these calls is kept: it is not a layout
  fix. The two calls that open the keyboard are kept too: `BottomSearchBar`
  when search becomes active, `RestorePhraseScreen` after the language
  selector closes.

## What the removals have in common

- Three problems are solved: keep clear of the status bar (8, 9, 10), keep
  clear of the navigation bar (1 to 9), keep clear of the keyboard (5, 11 to
  16, 19). A fourth appeared in the page-by-page pass: keep clear of a button
  that floats over the content (17, 18, 20 to 22).
- The keyboard's inset already contains the navigation bar's height. Two
  places that each add one of them lift the content too far while the
  keyboard is open; one place that knows both does not.
- A list wants the opposite of a pinned button: the list should reach the
  screen edge, the button should not. Padding the whole screen (1) cannot give
  both.

## To-do list: fixed numbers removed from the pages

Found by reading every `HSPage` subclass and every file that calls
`HSScaffold` (214 files in `walletkit` and the chain modules). None of these
mentions an inset, so no search finds them. Each line is one removal; tick it
when the screen has been checked and either left as it is or given a shared
solution. The removed code is quoted so it can be put back as it was.

### 20. A fixed spacer clears something that floats over the list

The list reaches under a floating element, and its last item was a spacer of
a guessed height.

Under `BottomSearchBar` (aligns itself `BottomCenter`, 48 dp high, 16 dp
vertical padding), removed `item { VSpacer(88.dp) }`:

- [x] `ManageAccountsPage`
- [x] `ManageWalletsPage`
- [x] `MarketSearchPage`
- [x] `SelectSwapCoinDialogScreen`
- [x] `OpenCryptoPayScreen`
- [x] `ReceiveTokenSelectScreen`
- [x] `RoiSelectCoinsPage`
- [x] `TokenSelectScreen`
- [x] `ContactsScreen`: has the bar and never had a clearance, so the last
  contacts ended under it. The list ends with `BottomSearchBarSpace()` like
  the others; its card is drawn row by row so that the space is outside it.

Done for the eight ticked lists: each ends with `item { BottomSearchBarSpace() }`
from `uiv3/components/bottom/BottomSearchBar.kt`. The spacer is sized like the
bar, `bottomEdgeSpace()` included, so it is right in both navigation modes and
no screen holds a number. Checked on the emulator on the Send token list in
both modes, light theme: the last row stops 16 dp above the bar. The other
seven use the same line and were not opened.

Under hand-pinned buttons. `ConfirmTransactionScreen`, `RestoreBlockchains`,
`SelectBlockchainsPage` and `WatchAddressPage` laid a button group over the
content. Their buttons are now in the bottom bar slot (step 3 of the plan at
the end of this file), so the content ends above them and needs no spacer of
its own:

- [x] `ConfirmTransactionScreen`: `VSpacer(height = 362.dp)` under its buttons
  (`Box` + `Alignment.BottomCenter` + `ButtonsGroupWithShade`). Every confirm
  page is built on it: swap, CrossPay, approve, revoke, speed up and cancel,
  Open CryptoPay, TON Connect, activate token.
- [x] `BalanceItems`: `contentPadding = PaddingValues(bottom = ListBottomPadding)`
  with `private val ListBottomPadding = 80.dp`, under the floating Add button.
  The button's own `padding(bottom = 24.dp)` and its show-or-hide from scroll
  state (`showsAddButton`) are kept. Put back as it was: without it the button
  covered the last row. The 80 dp is the button's 32 dp and 24 dp on each side.
  A main tab has no inset to count, so a fixed value is right here. Checked on
  the emulator, three buttons, light theme.
- [x] `RestoreBlockchains`: `item { VSpacer(height = 100.dp) }` under a button
  column at `BottomCenter`.
- [x] `SelectBlockchainsPage`: `item { VSpacer(height = 100.dp) }`, the same.
- [x] `NearAccountPickerPage`: `VSpacer(120.dp)`, the same.
  `NearAccountNamePage` has the button column and never had a spacer. Both
  pages now put the scrolling content in a `weight(1f)` column with the button
  under it in `ButtonsGroupVertical`, so nothing is covered, no spacer is
  needed, and the button is clear of the gesture handle. Not opened on a
  device.
- [x] `WatchAddressPage`: `VSpacer(72.dp)` under `ButtonsGroupWithShade` in a
  `Box` at `BottomCenter`.
- [x] `SwapPage`: `VSpacer(height = 32.dp)` under the notices and action
  button (what was left of solution 17). The fixed spacer stays out, but the
  problem of 17 was real: on a phone, with the keyboard open, the suggested
  path card ended under the action button and could not be scrolled clear.
  On `SwapPage`, `SendV2Screen` and `CrossPayTab` the action button no longer
  lies over the form: the scrolling form takes the room above and the button
  is placed under it in the same column, so nothing can end behind it and no
  spacer is needed. On Swap the two amount inputs scroll with the rest of the
  form, so that with the keyboard open the whole form can be moved.
- [x] `SendConfirmationScreen`: `.padding(bottom = 106.dp)` on the scrolled column.
- [x] `ZcashMigrationScreen`: `.padding(bottom = 106.dp)`.
- [x] `ResendBitcoinPage`: `.padding(bottom = 106.dp)`.
- [x] `RestorePhraseScreen`: `VSpacer(72.dp)` ending the scrolled column.

Checked by reading all four: none of the paddings is put back. The button is
in the `bottomBar` slot (`SendConfirmationScreen`, `ZcashMigrationScreen`) or
below a `weight(1f)` column (`ResendBitcoinPage`, `RestorePhraseScreen`), so
the content cannot end under it and the padding only added empty scrolling.
What is left belongs elsewhere:

- The three that use `ButtonsGroupWithShade` end their scrolling content with
  `ButtonsGroupShadeSpace()`, as section 22 says.
- `ResendBitcoinPage` places its button by hand with nothing above it, so a
  long form ends flush against the button. It is in the "Bottom elements
  pinned by hand" list.

The send confirmation was opened on the emulator for ETH, three buttons, light
theme: the content ends far above the button. The other three were not
opened.

### 22. A trailing spacer clears the button shade

`ButtonsGroupWithShade` draws itself with `.offset(y = -(24.dp))`, so its
gradient covers the last 24 dp of whatever is above it, from the `bottomBar`
slot too. Screens ended their content with a spacer of 24 dp or more to
compensate. The offset itself is kept.

Button below a `weight(1f)` scroll column, inside the content:

- [x] `AddRpcScreen`: `VSpacer(60.dp)`
- [x] `AddMoneroNodeScreen`: `Spacer(Modifier.height(60.dp))`
- [x] `AddZanoNodeScreen`: `Spacer(Modifier.height(60.dp))`
- [x] `AddZcashEndpointScreen`: `Spacer(Modifier.height(60.dp))`
- [x] `PassKeyTermsPage`: `VSpacer(56.dp)`
- [x] `MarketSignalsPage`: `VSpacer(height = 50.dp)`
- [x] `RsiSettingsScreen`: `VSpacer(32.dp)`
- [x] `MacdSettingsScreen`: `VSpacer(32.dp)`
- [x] `EmaSettingsScreen`: `VSpacer(32.dp)`
- [x] `BackupLocalPassword`: `VSpacer(32.dp)`
- [x] `CreateAccountPasskeyPage`: `VSpacer(32.dp)`
- [x] `BtcBlockchainSettingsPage`: `Spacer(Modifier.height(32.dp))`
- [x] `BlockchainsSelectorPage`: `VSpacer(height = 32.dp)`
- [x] `MarketFiltersPage`: `VSpacer(32.dp)` ending `AdvancedSearchContent`
- [x] `RestorePrivateKeyScreen`: `VSpacer(32.dp)`
- [x] `RestoreLocalPage`: `VSpacer(32.dp)`
- [x] `CreateAccountStandardPage`: `VSpacer(24.dp)`
- [x] `AddressPage`: `Spacer(Modifier.height(24.dp))`
- [x] `SectorsSelectorPage`: `VSpacer(24.dp)`
- [x] `TransactionsFilterPage`: `VSpacer(24.dp)`

Button in the `bottomBar` slot:

- [x] `Eip20ApprovePage`: `VSpacer(height = 32.dp)`
- [x] `SelectBackupItemsScreen`: `VSpacer(height = 32.dp)`
- [x] `SplitSwapRecipientsPage`: `VSpacer(32.dp)`
- [x] `SwapSettingsSlippagePage`: `VSpacer(32.dp)`
- [x] `EnterBirthdayHeightPage`: `Spacer(Modifier.height(24.dp))`
- [x] `TonConnectNewScreen`: `VSpacer(24.dp)`

Never had a spacer, so the shade already covered the end of the content;
nothing removed:

- [x] `RecoveryPhrasePage`, `SecretKeyScreen` (private key pages),
  `ShowExtendedKeyPage`, `ShowMoneroKeyPage`

Done from one definition. The fade is wanted, so the offset stays, and
scrolling content above the group ends with `ButtonsGroupShadeSpace()`
(`modules/evmfee/SharedComposables.kt`), a spacer of the shade's height that
shares its constant with the gradient and the offset. It is placed on all 30
screens above and the three of section 21 that use the group, the four that never had a spacer included, in the place the
old spacer had. A new screen with scrolling content above the group needs it
too. Checked on the emulator, three buttons, light theme, on Market filters
and its Blockchains list scrolled to the end: the last card ends whole, 24 dp
above the button, and rows still fade under the shade mid-scroll. The other
28 were not opened.

Not removed: `SetDuressPinSelectAccountsPage` ends with
`VSpacer(height = 32.dp)` after each section, which reads as section spacing.

### 23. A wait lets the keyboard leave before navigating

Search is switched off, then the navigation waits. The wait is removed; the
navigation runs at once.

- [x] `ContactsScreen`: `delay(200)` before opening a contact.
- [x] `MarketSearchPage`: `delay(200)` before opening a coin, `delay(500)`
  before opening the filters page.
- [x] `OpenCryptoPayScreen`: `delay(200)` before paying with the chosen token.
- [x] `TokenSelectScreen`: `delay(200)` before returning the chosen token.

None of the waits is put back. Recorded on the emulator, three buttons, light
theme, with the keyboard open: picking a token from the Send list and opening
a coin from Market Search. The next page slides in at once while the keyboard
slides away under it, the next page is laid out at full height from its first
frame, and on return the list is whole. The closing of the keyboard on every
page change in `Nav3` is what makes the waits unnecessary. `ContactsScreen`,
`OpenCryptoPayScreen` and the Market Search filters page follow the same
pattern and were not opened.

## Left in place

These are layouts and behaviours, not fixed numbers: taking one out needs
something to put in its place. They stay as they are and are listed so each
gets a decision. The bottom search bar, the Add button on Balance and the
info card on Send and CrossPay float over the content by design and keep
floating.

### Bottom elements pinned by hand

Most pinned buttons are now in the `bottomBar` slot of `HSScaffold` (see the
plan at the end of this file), among them `BackupKeyPage`,
`SetDuressPinIntroPage`, `TonConnectMainScreen`, `WCSessionScreen` and the
UTXO expert mode bars, which were listed here. What is still pinned by hand:

- [ ] `EnterAddressScreen`: `BoxWithConstraints(weight(1f))` with
  `heightIn(min = maxHeight)` and the custom `LastFillsColumn` layout, then a
  `Box` with the button below it.
- [ ] `ResendBitcoinPage`: `Spacer(weight(1f))`, then the button with
  `padding(bottom = 32.dp)`.
- [ ] `ReleaseNotesPage`, `CoinAuditsPage`, Premium `UiElements`: a footer or
  button below a `weight(1f)` block.
- [ ] `NearAccountPickerPage`, `NearAccountNamePage`: the button in
  `ButtonsGroupVertical` below a `weight(1f)` column. `RestoreBlockchains`
  has the same group in the `bottomBar` slot. None of the three has the
  shade; whether they should is undecided.
- [ ] `CoinOverviewScreen`: Buy and Sell in `ButtonsGroupWithShade` inside a
  tab's content, because the tab loads the data they depend on.
- [ ] `SendV2Screen`: the Private Send card over the content is made opaque
  and deaf to touches (`.background(lawrence).pointerInput(Unit) {}`).

### Screen-size arithmetic

- [ ] `PinScreen`: `BoxWithConstraints`, 72 dp under the keypad when the
  height is below 700 dp, otherwise 104 dp. It is the only bottom clearance on
  the passcode pages.

### Pages outside the scaffold

- [ ] `PinScreen` (set, confirm, duress passcode pages): a raw `Box` with its
  own 64 dp top bar.
- [ ] Premium pages (`UiElements`), `EntryPage`, the lock overlay in `Nav3`.
- [ ] `RootedDeviceScreen`: a bare column that `MainPage` shows, with no top
  bar.
- [ ] `QRScannerActivity`: its own activity, the camera preview fills the
  window.

These pad for the system bars by hand because `HSScaffold` always draws a top
bar with a title. A scaffold without a top bar would let them use the shared
template; that is not done on this branch.
- [ ] `MarketWidgetConfigurationActivity`: its own activity around
  `HSScaffold`.
- [ ] Own windows: `ReceiveAddressScreen`'s amount `Dialog`, the Monero
  account name sheet, `MarketPlatformPage`'s info sheet (32 dp under its
  button), `TonConnectMainScreen`'s `ModalBottomSheetLayout`.

### The keyboard is steered by hand

The same few behaviours are written out screen by screen. For each, find out
whether one shared solution or one shared composable can replace the copies.
Closing the keyboard on every page change is already done once, in `Nav3`,
and is kept as it is (see "What is still in place").

- [ ] **Closed when a list scrolls:**
  `LaunchedEffect(lazyListState.isScrollInProgress) { isSearchActive = false }`
  in `ContactsScreen`, `ManageWalletsPage`, `MarketSearchPage`,
  `OpenCryptoPayScreen`, `ReceiveTokenSelectScreen`, `RoiSelectCoinsPage`,
  `TokenSelectScreen`.
- [ ] **Focus cleared before an action:** `focusManager.clearFocus()` in
  `SwapPage` (tab switch, percent chips, selectors), `SendV2Screen` (tab
  switch, percent chips), `CrossPayTab`, `ContactScreen` (save, back, discard
  sheet).
- [ ] **Opened on entry:** a `FocusRequester` in `SwapPage`, `SendV2Screen`,
  `ContactScreen` (from `onGloballyPositioned`), `ReceiveAddressScreen`'s
  dialog (from a `SideEffect`), `EnterBirthdayHeightPage` (after clearing);
  `MarketSearchPage` opens with search active.
- [ ] **Shown only with the keyboard:** the word suggestions bar of
  `RestorePhraseScreen` (`observeKeyboardState()`). It is part of that page's
  bottom bar, under the Next button, so that it sits on the keyboard.

### End spacing with nothing to clear

A spacer of 24 to 36 dp ends the content and nothing is pinned or floating.
This is taken as design spacing and not listed per file; it is on most
settings, info, market list and network pages. Worth a look because they are
larger or doubled:

- [ ] `MoneroNetworkPage`, `ZanoNetworkPage`, `ZcashNetworkPage` (60 dp)
- [ ] `BlockchainSettingsPage`, `TransactionDoubleSpendInfoPage` (44 dp)
- [ ] `CoinRankPage`, `CoinMajorHoldersPage`, `WCSessionList`, `AboutPage`
  (two spacers, about 64 dp)
- [ ] `TransactionsScreen` (`VSpacer(20.dp)` + `VSpacer(70.dp)`),
  `MainSettingsScreen` (`padding(bottom = 36.dp)`)
- [ ] `SwapSelectProviderPage`: the spacer follows the scroll container
  instead of ending it.

## What the page-by-page pass shows

- Three shared pieces cause most of 20 and 22: `BottomSearchBar`,
  `ConfirmTransactionScreen` and the shade offset of `ButtonsGroupWithShade`.
  Each made its callers guess a height. A piece that reserves its own room
  removes the guess in about fifty screens.
- Buttons were pinned in four different ways: the `bottomBar` slot, below a
  `weight(1f)` column, over the content at `BottomCenter`, and by a weighted
  spacer. Only the first lets one shared place pad for the navigation bar, so
  the button groups were moved there.

## Solutions put back

### The two scaffolds

`uiv3/components/HSScaffold.kt` holds the rule for every page:

- `HSScaffold` ends above the three-button navigation bar. The whole
  scaffold, content and bottom bar, is padded for `WindowInsets.tappableElement`,
  which is the bar's height with three buttons and zero with gestures. The
  page background (`tyler`) is painted first, so it reaches the screen edge
  behind the buttons. In gesture mode the page reaches the screen edge and
  the handle is drawn over it. A screen needs no inset handling of its own.
  This replaces solutions 1, 2 and 4: the bottom bar is lifted with the
  content, so a pinned button does not pad itself.
- `HSScaffoldEdgeToEdge` lets the content reach the screen edge behind the
  navigation bar. The content receives the height the bar covers as
  `PaddingValues`, for a list to pass on as `contentPadding`, so that the last
  row can be scrolled clear. Its bottom bar is kept above the three-button bar.
  No screen uses it yet; the coin page and Transactions are the first
  candidates.

A page is on `HSScaffold` unless it is moved on purpose.

Both scaffolds pad for the bottom side of `tappableElement` only. Its top
side is the status bar, in both navigation modes, and the top bar handles
that. `HSScaffoldEdgeToEdge` takes its bottom bar as an optional parameter:
without one nothing is laid out in the slot, so the content keeps the full
height.

### The keyboard

Both scaffolds also pad for `WindowInsets.ime`. `HSScaffold` takes the larger
of it and the three-button bar, since the keyboard's inset contains the
navigation bar. With the keyboard open a page ends at its top: the content
gets shorter and scrolls, and whatever is pinned to the bottom rises with it,
in the `bottomBar` slot or placed by hand. `bottomEdgeSpace()` adds nothing
then, so a button sits 16 dp above the keyboard.

This replaces solutions 11, 12 and 13. Not put back: Swap's own keyboard
following (14). Pages outside the scaffolds and bottom sheets are not covered.

### Notices that give their place to the keyboard

`HiddenWithKeyboard { … }` in `uiv3/components/HiddenWithKeyboard.kt` shows
its content only while the keyboard is closed (`WindowInsets.isImeVisible`).
It wraps the notices pinned above the action button: the Swap notices, the
Private Send note and the CrossPay note. This is solution 15 again, without
the custom inset it used to read.

### Space under pinned and floating elements

`Modifier.bottomEdgeSpace()` in `uiv3/components/bottombars/BottomEdgeSpace.kt`
adds the space between a pinned element and the screen edge: the navigation
bar's height, and at least 24 dp, the height the design reserves for the
gesture handle. Both parts are window insets, so what an ancestor has padded
for is not added again:

| Where | Three buttons | Gestures |
|---|---|---|
| Inside `HSScaffold` | 0, the scaffold has padded | 24 dp |
| Inside a main tab | 0 | 0, the main screen has counted the bar |

It is applied in `ButtonsGroupVertical`, `ButtonsGroupHorizontal`,
`ButtonsGroupWithShade` (inside its background) and `BottomSearchBar`. A
container and an element inside it may both apply it without doubling.

Not applied: the `bottomBar` slot of `HSScaffold` (an empty slot would still
take 24 dp and lift the content), the Add button on Balance (a main tab), and
the hand-made button columns and footers of the "Left in place" list, which
get it by moving to a shared container.

It is for pinned and floating elements only. A list reaches the screen edge
and takes its room as content padding.

## Problems found without them

To be filled in as screens are checked, per navigation mode and theme.

| Screen | What is wrong | Solution to apply |
|---|---|---|
| Send | Next is behind the three-button bar. Same cause as Swap; not rechecked after the scaffold change. | 1 |
| Main tabs | Done. The tab bar was behind the three-button bar. Without a fixed height Material's `NavigationBar` pads itself correctly but is at least 80 dp tall, so solution 7 is back unchanged: the bar keeps 56 dp and the column around it paints `blade` first and pads for the navigation bar second. Checked on the emulator in both navigation modes, light theme. | 7, restored in `MainPage` |
| Swap opened as a page (from Balance) | Done. Three buttons: the action button is 16 dp above the bar. Gestures: the page reaches the edge with no grey strip and the button ends 40 dp above it, clear of the handle. As a main tab nothing changed. Checked on the emulator in both modes, light theme. | The two scaffolds and `bottomEdgeSpace()` |
| Keyboard on Swap opened as a page, Send token search and Enter Address | Done. The action button, the search bar and Next sit right above the keyboard. Checked on the emulator, light theme: Swap and the search bar in both modes, Enter Address with three buttons. | The keyboard, in the two scaffolds |
| Keyboard on Swap as a main tab | Nothing wrong: the scaffold inside the tab pads for what is left of the keyboard after the tab bar, so the button sits right above it. Checked with three buttons, light theme. | The keyboard, in the two scaffolds |
| Swap with the "No quotes available" card | Nothing wrong with the keyboard open: the card and the button both fit. The notices above the button (old solution 15) were not reproduced. | |
| Premium page, the subscription thank-you page and the plan sheet | Done. The close cross was 1 dp under the status bar's lower edge; the design has a 64 dp row for it below the status bar. The shared `PremiumPage` layout pads its content for the status bar again, while its glow still reaches the edges. The buttons are clear of the three buttons and of the handle through `bottomEdgeSpace()`. Premium page checked on the emulator; the thank-you page uses the same layout and was not opened. | 8, in `PremiumPage`, for the top only |
| Swap and Send, switching tabs with the keyboard open (14) | The tab being left follows the closing keyboard down while it fades out: its button is seen sliding for one or two frames. The new tab opens with the keyboard closed and the button at the bottom. Checked on Swap opened as a page, three buttons, light theme. | |
| Swap and Send, notice above the button with the keyboard open (15) | Done. The Split Swap, Private Send and CrossPay notes stayed visible with the keyboard open; on CrossPay the note started 5 dp under the "You will pay" row, with no room for another row. They are hidden while the keyboard is open and come back when it closes. Checked on the emulator with three buttons, light theme. | `HiddenWithKeyboard` |
| Swap, returning from the token selector (16) | Nothing wrong: the keyboard is closed on leaving and the button is at the bottom from the first frame on return. The provider list was not opened. | |
| Swap and Send, end of the content under the floating button (17) | Not seen: every form tried ends above the button. Needs a quote on the Split or CrossPay tab to show. | |
| Send and CrossPay, focused field behind the button (18) | Not seen. On Send BTC the focused memo field and its hint stay above the button with the text keyboard open, about 65 dp clear on a 2400 px screen. A shorter screen or a longer form was not tried, and no CrossPay field below the amount was reached. | |
| Send and CrossPay, keyboard left open after an action (19) | Nothing wrong where checked: switching tabs and opening Pay With both close the keyboard. The risky address confirmation and the action button were not reached. | |
| Bottom sheets (6) | Nothing wrong. Material 3's `ModalBottomSheet` pads its content for the navigation bar by default, and the three places that open one (`BottomSheet`, `BottomSheetContent`, the nav3 sheet scene) leave that default alone, so the padding that was removed added nothing. The sheet's colour reaches the screen edge behind the buttons and the handle. Checked on the emulator in both modes, light theme, with the New Wallet sheet and the Premium plan sheet. Not opened: a sheet shown from a page through `BottomSheetContent`, and the two Material 2 `ModalBottomSheetLayout` screens (`ReceiveActivatableTokenScreen`, `TonConnectMainScreen`). | None needed |
| UTXO expert mode, Bitcoin and Monero (4) | The 62 dp bar with Select All and Unselect All is in the `bottomBar` slot, so the scaffold keeps it above the three buttons. In gesture mode it ended at the screen edge, under the handle. The space under it is `bottomEdgeSpace()`, which the `bottomBar` slot of `HSScaffold` now adds for every bar: nothing more with three buttons, 24 dp with gestures. Checked on the emulator in both modes, light theme, on the Bitcoin screen; the Monero one has the same bar and was not opened. | `bottomEdgeSpace()` on the bar |
| Passcode pages (8) | Done. The back arrow was under the status bar, and the room under the keypad reached behind the three buttons. `PinScreen` pads its content for both bars again, while its glow still reaches the edges; the set, confirm and unlock pages all use it. Checked on the emulator in both modes, light theme, on the set-passcode page, with a build that allowed screenshots there. | 8, in `PinScreen` |
| QR scanner (10) | Done. The back arrow was under the status bar, since the top bar it uses no longer pads itself, and the buttons touched the three-button bar. The bar over the camera preview pads for the status bar, and the button column takes `bottomEdgeSpace()` with 24 dp above it, which keeps the 48 dp of gesture mode. Checked on the emulator in both modes without camera permission. | `statusBarsPadding()` and `bottomEdgeSpace()` in `QRScannerScreen` |
| Markdown and release notes pages (8) | Nothing to do: both are on `HSScaffold`, so the padding removed from their content was redundant. Not opened. | |
| Dark theme, three buttons | Pages on `HSScaffold` show a black strip (`tyler`) behind the buttons under dark grey content (`lawrence`): Swap, Send token list, Enter Address, Manage Wallets. In gesture mode the content reaches the edge and there is no strip. Accepted: the strip has the top bar's colour in both themes, as in light theme. | |
| Welcome screen | Done. The consent line was behind the three buttons, and the text was centred against a space that started under the status bar. The content pads for the status bar and takes `bottomEdgeSpace()` at the bottom; the 34 dp minimum is gone, since the design now has 16 dp under the consent line and 24 dp for the handle. Checked with the e2e build on the emulator in both modes, light theme. | 9, with `bottomEdgeSpace()` |

## Checked on a device at the end

A phone with a 1080 x 2400 screen, the end-to-end build:

- Gestures, light theme: the end of the Balance list, the Send token list,
  Market filters and its Blockchains list, an EVM send confirmation while
  loading and loaded, the restore blockchains list, the watch address page,
  the recovery phrase and private key pages, the Bitcoin coin page, the add
  node and new wallet forms with the keyboard, the set passcode page and the
  QR scanner.
- Three buttons, dark theme: Balance, the Send token list, Market filters, a
  send confirmation, and the recovery phrase import with the keyboard open.

Found there and fixed: the word suggestions bar of the recovery phrase import
showed above the Next button.

Not opened on any device: the NEAR account pages, the Monero UTXO screen,
the swap info page with its refund button, the rooted device screen and the
Zcash migration page.

## Done last: the bottom bar slot pads, the button group does not

Done after sections 20 to 23 of the to-do list.

Today the space above the handle is added by each pinned component:
`ButtonsGroupWithShade`, the two `ButtonsGroup` containers, the search bar,
and, until step 1, by hand on a bar that is none of these (the UTXO expert
mode bars). The
aim is one place for everything in a page's bottom bar: the `bottomBar` slot
of `HSScaffold`.

Where `ButtonsGroupWithShade` is used, 45 places:

| Placement | Count |
|---|---|
| In the `bottomBar` slot of `HSScaffold` | 14 |
| Inside the content of an `HSScaffold` page: under a `weight(1f)` column, or over the content at `BottomCenter` | 28 |
| Outside `HSScaffold`: `CoinOverviewScreen`, `RootedDeviceScreen`, a sheet in `manageaccount/ui/SharedComponents` | 3 |

Because of the 28, the modifier cannot leave the component yet. The steps:

1. **The slot pads.** `HSScaffold` wraps its bottom bar in
   `bottomEdgeSpace()`. `bottomBar` becomes nullable with `null` as the
   default, as in `HSScaffoldEdgeToEdge`: a wrapper around an empty slot would
   still take 24 dp in gesture mode and lift the content of every page
   without a bar. The two UTXO screens drop their own `bottomEdgeSpace()`.
   `SwapInfoPage` passes a bar whose content is conditional; it passes `null`
   when it has nothing to show. Nothing doubles in the 14 screens: the space
   is counted through window insets.

   Done. A page without a bar (Security), the Bitcoin UTXO screen and the
   Bitcoin send confirmation were captured on the emulator in both navigation
   modes, light theme, on the build before the change and after it: the
   bottom of each is the same to the pixel. The Monero UTXO screen and
   `SwapInfoPage` with its refund button were not opened.
2. **The shade keeps its place.** Dropping the `.offset(y = -(24.dp))` of
   `ButtonsGroupWithShade` was considered and rejected: the gradient would
   cover nothing, and scrolling content would no longer fade out under it.
   Section 22 is settled with `ButtonsGroupShadeSpace()` instead.
3. **The button groups move into the slot.** Done for the 32 uses of
   `ButtonsGroupWithShade` that sat inside the content of an `HSScaffold`
   page (the count of 28 above missed the pages that use it through
   `ActionButton`), and for the plain button of `RestoreBlockchains`, which
   is now in `ButtonsGroupVertical`. Where the group lay over the content
   (`ConfirmTransactionScreen`, which every confirm page is built on,
   `WatchAddressPage`, `SelectBlockchainsPage`), the content ends with
   `ButtonsGroupShadeSpace()`. `ConfirmTransactionScreen` passes no bar while
   it is loading. Market filters, its Blockchains list and the ETH send
   confirmation were captured on the emulator in both navigation modes, light
   theme, before the move and after it: the same to the pixel apart from
   prices. The other screens were not opened.
4. **`ButtonsGroupWithShade` loses `bottomEdgeSpace()`.** Done. Two uses are
   not in a bottom bar slot and wrap the group in `bottomEdgeSpace()`
   themselves: `RootedDeviceScreen`, which `MainPage` shows without a
   scaffold, and the Buy and Sell buttons of `CoinOverviewScreen`, a tab
   inside the content of `CoinPage`'s scaffold whose buttons depend on data
   the tab loads. `ActionButton` in `manageaccount/ui/SharedComponents` is
   used only in slots. Checked on the emulator, light theme: Market filters
   in both navigation modes and the Bitcoin coin page with three buttons are
   unchanged. The coin page's buttons in gesture mode and the rooted device
   screen were not seen.

`ButtonsGroupVertical`, `ButtonsGroupHorizontal` and `BottomSearchBar` keep
the modifier: they float over the content and are not in the slot.
