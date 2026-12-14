# Window insets

The app draws edge to edge: its window covers the area behind the status bar
and the system navigation bar, and the keyboard opens over it. Whatever must
stay clear of those areas is padded in a few shared places, listed here. A
screen adds no inset padding of its own; the rules for writing one are in
`AGENTS.md`, "System bars and the keyboard".

Paths are relative to
`walletkit/src/main/java/io/horizontalsystems/walletkit/` unless a module is
named.

## Where the padding comes from

| What | Where | Effect |
|---|---|---|
| `enableEdgeToEdge()` | `core/BaseActivity.kt` | The window covers both system bars. |
| `isNavigationBarContrastEnforced = false` | `core/BaseActivity.kt` | Android draws no scrim behind the three-button bar. |
| `HSScaffold` | `uiv3/components/HSScaffold.kt` | Every page: the top bar clears the status bar, the page ends above the three-button bar and above the keyboard, the bottom bar clears the gesture handle. |
| `Modifier.bottomEdgeSpace()` | `uiv3/components/bottombars/BottomEdgeSpace.kt` | Space between a pinned or floating element and the screen edge. |
| Material 3 `Scaffold` and the tab bar | `modules/main/MainPage.kt` | The main tabs' content is padded for the status bar and the tab bar. |
| Material 3 `ModalBottomSheet` defaults | `BottomSheet`, `BottomSheetContent`, the nav3 sheet scene | A sheet's content is padded for the navigation bar; its colour reaches the screen edge. |
| `activity.currentFocus?.hideKeyboard(activity)` | `modules/nav3/Nav3.kt` | The keyboard closes whenever the top page or the lock state changes. |

### The scaffold

`HSScaffold` pads the whole page, content and bottom bar, for the bottom side
of `WindowInsets.tappableElement` joined with `WindowInsets.ime`.

- `tappableElement` is the navigation bar's height with three buttons and
  zero with gestures. With three buttons the page ends above the bar and the
  page background (`tyler`) shows behind the buttons. With gestures the page
  reaches the screen edge and the handle is drawn over it.
- Only the bottom side is taken: the top side of `tappableElement` is the
  status bar, which the top bar handles.
- Some phones report a tappable area in gesture mode too, taller than the
  navigation bar they draw. The tappable area is counted only when the
  navigation bar is as tall as it, which is the three-button case.
- With the keyboard open the page ends at the keyboard's top: the content
  gets shorter and scrolls, and the bottom bar rises with it.
- The `bottomBar` is wrapped in `bottomEdgeSpace()`, so a bar needs no
  padding of its own. Without a bar nothing is laid out there; a wrapper
  around an empty slot would take 24 dp from every page in gesture mode.

It is the only scaffold. No page lets its content reach the screen edge
behind the three-button bar; if one should, that is an option to add to
`HSScaffold`, not a second scaffold.

### `bottomEdgeSpace()`

The navigation bar's height, and at least 24 dp, the height the design
reserves for the gesture handle. The minimum is deliberate: in gesture mode
phones report a lower bar, about 15 dp on some and none with the handle
hidden, and a pinned button must not sit closer to the edge there. Both parts are window insets, so what an
ancestor has padded for is not added again, and a container and an element
inside it may both apply it:

| Where | Three buttons | Gestures |
|---|---|---|
| Inside `HSScaffold` | 0, the scaffold has padded | 24 dp |
| Inside a main tab | 0 | 0, the main screen has counted the bar |

It is applied by the `bottomBar` of `HSScaffold`, by `ButtonsGroupVertical`
and `ButtonsGroupHorizontal`, and by `BottomSearchBar`. It is for pinned and
floating elements only: a list reaches the screen edge and takes its room as
content padding.

### Content under an overlay

Two shared pieces lie over the end of the content, and each has a spacer that
ends the scrolling content under it:

| Overlay | Spacer | Why it overlaps |
|---|---|---|
| `ButtonsGroupWithShade` in a bottom bar (`modules/evmfee/SharedComposables.kt`) | `BottomBarShadeSpace()` (`uiv3/components/BottomBarShadeSpace.kt`) | Its gradient is drawn 24 dp over the content, so that scrolling content fades out under the buttons. |
| `BottomSearchBar` (`uiv3/components/bottom/BottomSearchBar.kt`) | `BottomSearchBarSpace()`, same file | The bar floats over the list. |

A page built on `ConfirmTransactionScreen` gets the shade spacer from it.

On Swap, Send and CrossPay the action button does not overlap: the scrolling
form takes the room above and the button is placed under it in the same
column.

### Notices and the keyboard

`HiddenWithKeyboard { … }` (`uiv3/components/HiddenWithKeyboard.kt`) shows its
content only while the keyboard is closed. It wraps the notices above the
action button on Swap, Private Send and CrossPay, which would otherwise take
the room the form needs.

## Pages outside the scaffold

`HSScaffold` always draws a top bar with a title, so pages without one pad
for the system bars by hand. A scaffold without a top bar would let them use
the shared template.

- `PinScreen` (set, confirm, duress and unlock): pads for both bars; its glow
  reaches the edges. The room under the keypad is 72 dp below a height of
  700 dp and 104 dp otherwise.
- Premium pages (`modules/usersubscription/ui/UiElements.kt`): pad for the
  status bar; the buttons are in `ButtonsGroupVertical`.
- The welcome screen: pads for the status bar and uses `bottomEdgeSpace()`.
- `QRScannerActivity`: its own activity; the bar over the camera preview pads
  for the status bar and the button column uses `bottomEdgeSpace()`.
- `RootedDeviceScreen`, shown by `MainPage`, and the Buy and Sell buttons of
  `CoinOverviewScreen`, a tab whose buttons depend on data the tab loads:
  each wraps its `ButtonsGroupWithShade` in `bottomEdgeSpace()`.

## Known and accepted

- With three buttons in the dark theme, a strip of `tyler` shows behind the
  buttons under `lawrence` content. It has the top bar's colour in both
  themes.
- On Swap and Send, switching tabs with the keyboard open: the tab being left
  follows the closing keyboard down while it fades out, so its button is seen
  sliding for a frame or two.
- The bottom search bar, the Add button on Balance and the info card on Send
  and CrossPay float over the content by design.

## Open

Layouts and behaviours that are still written screen by screen. Each needs a
decision: move to a shared piece, or stay.

### Bottom elements pinned by hand

- [ ] `EnterAddressScreen`: `BoxWithConstraints(weight(1f))` with
  `heightIn(min = maxHeight)` and the custom `LastFillsColumn` layout, then a
  `Box` with the button below it.
- [ ] `ResendBitcoinPage`: `Spacer(weight(1f))`, then the button with
  `padding(bottom = 32.dp)`.
- [ ] `ReleaseNotesPage`, `CoinAuditsPage`, Premium `UiElements`: a footer or
  button below a `weight(1f)` block.
- [ ] `NearAccountPickerPage`, `NearAccountNamePage`
  (`walletkit-chain-near`): the button in `ButtonsGroupVertical` below a
  `weight(1f)` column. `RestoreBlockchains` has the same group in its bottom
  bar. None of the three has the shade; whether every bottom bar should have
  it, drawn by the scaffold, is undecided.
- [ ] `BackupKeyPage`: the content does not scroll.

### Other windows

- [ ] `MarketWidgetConfigurationActivity`: its own activity around
  `HSScaffold`.
- [ ] `ReceiveAddressScreen`'s amount `Dialog`, the Monero account name
  sheet, `MarketPlatformPage`'s info sheet (32 dp under its button), and the
  Material 2 `ModalBottomSheetLayout` of `TonConnectMainScreen` and
  `ReceiveActivatableTokenScreen`.

### The keyboard is steered by hand

- [ ] **Closed when a list scrolls:**
  `LaunchedEffect(lazyListState.isScrollInProgress) { isSearchActive = false }`
  in `ContactsScreen`, `ManageWalletsPage`, `MarketSearchPage`,
  `OpenCryptoPayScreen`, `ReceiveTokenSelectScreen`, `RoiSelectCoinsPage`,
  `TokenSelectScreen`.
- [ ] **Focus cleared before an action:** `focusManager.clearFocus()` in
  `SwapPage`, `SendV2Screen`, `CrossPayTab` and `ContactScreen`.
- [ ] **Opened on entry:** a `FocusRequester` in `SwapPage`, `SendV2Screen`,
  `ContactScreen`, `ReceiveAddressScreen`'s dialog and
  `EnterBirthdayHeightPage`; `MarketSearchPage` opens with search active.
- [ ] **Shown only with the keyboard:** the word suggestions bar of
  `RestorePhraseScreen` (`observeKeyboardState()`). It is part of that page's
  bottom bar, under the Next button, so that it sits on the keyboard.

### End spacing

A spacer of 24 to 36 dp that ends content with nothing pinned or floating is
design spacing. These are larger or doubled:

- [ ] `MoneroNetworkPage`, `ZanoNetworkPage`, `ZcashNetworkPage` (60 dp)
- [ ] `BlockchainSettingsPage`, `TransactionDoubleSpendInfoPage` (44 dp)
- [ ] `CoinRankPage`, `CoinMajorHoldersPage`, `WCSessionList`, `AboutPage`
  (two spacers, about 64 dp)
- [ ] `TransactionsScreen` (`VSpacer(20.dp)` + `VSpacer(70.dp)`),
  `MainSettingsScreen` (`padding(bottom = 36.dp)`)
- [ ] `SwapSelectProviderPage`: the spacer follows the scroll container
  instead of ending it.

### Not guarded

- [ ] No architecture test keeps inset modifiers out of screens.

### Not yet seen on a device

- [ ] The NEAR account pages, the Monero UTXO screen, the swap info page
  with its refund button, the rooted device screen, the Zcash migration page,
  the birthday height page and the duress wallet selection.
