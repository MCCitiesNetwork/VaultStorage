# Place all — design

Date: 2026-12-06
Status: implemented
After the standardisation programme. Depends on step 6 (menus) and step 3 (placement).

## Goal

A player with many vaults places them one right-click each, with no menu in between. A player
asked for this after facing 450 vaults, each of which takes five menu steps today.

## What the player gets

- **A "Place all" button on the vault list**, after the vaults and before Previous and Next.
- Pressing it closes the menu, sends one chat line of instruction and starts the mode. No
  screen comes in between.
- **The action bar names the next vault**: what it was, where it stood, and how many are left.
  It also says whether the block looked at is a place the player may use.
- **A right-click places the next vault** against the clicked face. A left-click stops the mode
  and says how many vaults are still stored.
- No dialog opens while the mode lasts. While a placement is in its database step the action
  bar says so, and further right-clicks do nothing.
- A placement that works is reported on the action bar only: 450 chat lines would bury
  everything else. A placement that does not work is one chat line.

## When the button is shown

| The list shows | Button |
| --- | --- |
| One owner's vaults: the player's own, or the owner staff searched for | shown |
| Everyone's vaults (staff, no search) | hidden |
| One vault, found by its id | hidden: Start Placement covers it |
| Nothing | hidden |

The player also needs `vaultstorage.action.place`. The button is added with `permissionButton`,
so the permission is checked again at the click, and each right-click checks it once more.

Everyone's vaults get no button because nobody wants every player's vaults in the order they
were captured.

## Which vaults, in what order

- **The queue is the list the button was on**: the same owner, in the list's order (oldest
  first, `createdTime, uuid`).
- **It starts at the first vault of the page shown** and runs to the end of the list. It does
  not wrap round to earlier pages.
- At the end the mode stops. If the owner has no vaults left the player gets the existing
  `placement.none-left`; otherwise a line saying how many are still stored.

What each outcome does to the queue:

| Outcome of a right-click | Queue |
| --- | --- |
| Placed | the next vault is now at the same position; read it |
| The vault no longer exists | the same: read the vault now at that position |
| The vault is in use (being edited or placed) | skip it: move one position on, and say so in chat |
| The spot is refused, occupied, or the placement failed | keep the same vault; the player tries again |
| No permission to place | stop the mode |

## Architecture

Three new classes in `placement`, and small changes to two menus. `VaultPlacementService`,
`PlacementRules` and `VaultPlacementMenu` are not changed: Start Placement behaves as it does
today.

| Type | What it is |
| --- | --- |
| `PlacementQueue` | Which vault is next. Holds the owner, a position and the vault last read. Reads through a one-method interface, `PlacementQueue.Source` (`VaultPage page(VaultFilter, int offset, int limit)`), which the plugin fills with `VaultRepository.page`. `after(Result)` applies the table above. Names no Bukkit type. |
| `PlacementSession` | One player's Place-all mode, a `Listener`, modelled on `CaptureSession`: a `busy` flag from a click until its placement has ended, and the same 100 ms guard against a left-click echoed by another plugin. It calls `VaultPlacementService.placeFromDatabaseRelativeAsync` for each vault and fires `PlayerPlaceVaultEvent` as Start Placement does. |
| `PlacementActionBar` | The bar for the mode, modelled on `CaptureActionBar`. It draws from fields the session sets on the main thread and never queries the database. |

Changes to existing classes:

- **`VaultListMenu`** keeps the scope it resolved in what it loaded, and adds the button when
  that scope is one owner and the page has entries. The button starts a `PlacementSession` with
  that owner and `paging.offset()`.
- **`VaultSessionManager`** is unchanged. The mode is the existing `Mode.PLACEMENT`, so starting
  capture mode or Start Placement ends it, and a quit ends it through `SessionQuitListener`.
- **`VaultStoragePlugin`** hands the session what it needs, as it does for capture.

The queue reads one vault at a time with `page(filter, position, 1)`. That is one count and one
query per placement, in the order the list uses, so there is no new mapper and no migration.

## Conventions that apply

- **Localisation.** New keys in `messages.yml`, each with a constant in `MessageKeys`:
  `list.place-all-btn`, and under `placement`: `all-started`, `all-action-bar-idle`,
  `all-action-bar-placeable`, `all-action-bar-not-placeable`, `all-action-bar-busy`,
  `all-skipped-in-use`, `all-stopped`, `all-finished`. Placeable and not placeable are two keys.
  The material, coordinates and count go in through `MessageContainer.value`.
- **Threading.** The queue is read on `plugin.databaseExecutor()` and the session's state is
  touched only on the main thread, as plain fields with a comment saying so. The action bar is a
  Bukkit timer, which may simply stop; it is started only while `plugin.isEnabled()`.
- **Menus.** The list is still described once in `build()`, so the Floodgate module draws the
  button on its form without a change.
- **Testing.** See below.

No config key, permission node, command or table is added.

## Error handling

- **The queue cannot be read** (database down): one chat line, `list.load-failed`, and the mode
  stops. Nothing is claimed at that point, so nothing is left in use.
- **A placement fails**: `VaultPlacementService` already releases the claim and answers with a
  message key. The session sends it and keeps the same vault.
- **The player quits during a database step**: the placement finishes as it does today; the
  session is ended by the quit and reads nothing more.
- **The server stops during a database step**: placements already run on `PluginTasks`, which
  finishes them.

## Testing

- **`PlacementQueueTest`**, with a fake `Source`: one case for each row of the outcome table,
  the start position, the end of the list with and without vaults left, and a list that shrank
  between two reads.
- **`MessageKeysTest`** covers the new keys as it stands.
- **Live, in `placement-edges`:**
  - three vaults placed with three right-clicks and no dialog in between, in list order
  - a left-click stops the mode and the remaining vaults are still stored
  - starting from page two leaves page one's vaults stored
  - a vault being edited is skipped and the one after it is placed
  - a second right-click while `holdVaultTables` holds the database step places one vault, not two
  - a refused spot keeps the same vault for the next click
  - the last vault ends the mode with `placement.none-left`
- **Live, in `vault-list`:** the button is hidden without the place permission, hidden for
  staff looking at everyone's vaults, and shown once staff search for one owner; from there it
  places only that owner's vaults.
- **Live, in `actionbar`:** the bar names the next vault and the count, and changes after a
  placement.

## Known limitations

- **The order cannot be chosen.** It is the list's order. A player who wants particular vaults
  first uses Start Placement for them.
- **A skipped vault is not offered again** in the same run. The player presses Place all again.
  Retrying inside the mode would need the queue to remember what it skipped, for a case that
  needs someone else to have the vault open.
- **The queue does not wrap.** Starting on a later page leaves the earlier ones, so a player
  can keep some vaults stored on purpose.
- **A vault removed from earlier in the list by someone else during the mode moves the queue one
  on**, and one vault is passed over until the next run. Positions are cheap and exact in every
  other case; following a vault id instead would need a new query.
- **A vault that fails to place every time blocks the vaults behind it.** A failed placement
  keeps the same vault next, so that a bad spot does not lose the player's place in the list.
  The player places such a vault with Start Placement, or staff look at why it fails.
- **Start Placement keeps its loading dialog**, because the list is loaded again after it.
- **The Bedrock form is untested live**, like every other form.

## As built

- **`PlacementQueue.Source` is filled where the mode starts**, with `plugin.repository()::page`,
  not by a field on the plugin: nothing else needs it.
- **The action bar says "Stored: n"**, the number of vaults the owner still has stored, earlier
  pages included. "n left" would have been wrong for a queue started on a later page.
- **`DynamicListener.runs(listener)` is new.** The session asks it before acting on an answer
  from the database, so a mode the player stopped or replaced meanwhile does nothing more.
- **The action bar's timer is started without asking `plugin.isEnabled()`.** The mode starts
  from a dialog click, which a disabled plugin does not receive.
- **A queue that cannot be read answers with `list.load-failed`**, not `placement.failed`: the
  vault before it may just have been placed, and that sentence says nothing was.
- **Nothing waits between two placements.** A right-click that arrives after a placement has
  ended places the next vault, wherever it lands.
- **A left-click counts the stored vaults again** before it answers, because a placement may
  have ended a moment earlier.
- **A review changed four things outside Place all.** `VaultPlacementService` is told whose vault
  the player was shown and refuses one transferred since. `BukkitPlacementWorld` reads every item
  before it places the block. Start Placement and capture mode refuse the off hand's half of a
  right-click. Start Placement's action bar, like this one, is about the spot a click would use.
