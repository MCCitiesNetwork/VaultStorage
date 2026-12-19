import { expect, sleep, test } from '@plugwright/runner';
import { Dialogs } from './dialogs.js';
import { MENU, operators, ordinary } from './players.js';
import { holdVaultTables, query, seedVaults, sql } from './database.js';
import {
    ActionBars, adminVaultActions, captureMode, dialogShown, dialogTitled, expectVaults, lock, lockedChest, openWindow,
    ownVaultActions, placeAllMode, placeFirstVault, vaultCount, vaultFor,
} from './vaults.js';
import { expectBlock, expectBlockState, expectItem, FLOOR, freshSpot, GROUND, leftClick, rightClick, rightClickBothHands, rightClickFace, rightClickWithEcho, standAt } from './world.js';

// Placing a vault back: where it may go, what it becomes, and what is left afterwards.

test('a target that is not empty refuses the placement, keeps the vault and returns to it',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z + 2} minecraft:stone`);
        const dialogs = new Dialogs(owner);

        await placeFirstVault(owner, dialogs, x + 2, z + 2);

        await expect(owner).toHaveReceivedMessage('already a block there');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'stone', 'stone-not-replaced');
        expect(vaultCount(owner)).toBe(1);
        // Back at the vault, to try somewhere else.
        (await dialogTitled(dialogs, 'Vault Action')).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await rightClick(owner, x + 3, GROUND, z + 2);
        await expect(owner).toHaveReceivedMessage('Vault placed.');
        await expectItem(server, x + 3, FLOOR, z + 2, 0, 'diamond', 'second-try-has-its-items');
    });

test('a left-click ends placement mode and the vault stays in storage',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        const dialogs = new Dialogs(owner);
        (await ownVaultActions(owner, dialogs)).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);

        await leftClick(owner, x, GROUND, z + 3);
        await expect(owner).toHaveReceivedMessage('Placement cancelled.');

        await rightClick(owner, x + 2, GROUND, z + 2);
        await sleep(1200);
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'nothing-placed-after-cancel');
        expect(vaultCount(owner)).toBe(1);
    });

test('a chest comes back facing the way it faced, and does not join a chest beside it',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = freshSpot();
        await operators(server, player, owner);
        await standAt(server, player, x, z);
        await standAt(server, owner, x, z + 1);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z} minecraft:chest[facing=east]`);
        await server.execute(`minecraft:item replace block ${x + 2} ${FLOOR} ${z} container.0 with minecraft:diamond 3`);
        await lock(owner, x + 2, z);
        await captureMode(player);
        await rightClick(player, x + 2, FLOOR, z);
        await expect(player).toHaveReceivedMessage('Vaulted.');

        // A neighbour facing the same way, which a chest placed by hand would join.
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z + 3} minecraft:chest[facing=east]`);
        await placeFirstVault(owner, new Dialogs(owner), x + 2, z + 2);
        await expect(owner).toHaveReceivedMessage('Vault placed.');

        await expectBlockState(server, x + 2, FLOOR, z + 2, 'chest[facing=east,type=single]', 'placed-chest-single-facing-east');
        await expectBlockState(server, x + 2, FLOOR, z + 3, 'chest[type=single]', 'neighbour-still-single');
    });

test('a vault is placed against the face that was clicked',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z + 2} minecraft:stone`);
        const dialogs = new Dialogs(owner);
        (await ownVaultActions(owner, dialogs)).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);

        // Face 5 is east: the vault goes one block east of the stone.
        await rightClickFace(owner, x + 2, FLOOR, z + 2, 5);

        await expect(owner).toHaveReceivedMessage('Vault placed.');
        await expectBlock(server, x + 3, FLOOR, z + 2, 'chest', 'placed-east-of-the-stone');
    });

test('a placed vault is locked for its owner, whoever placed it',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        const staffDialogs = new Dialogs(player);

        // Staff place the owner's vault from the admin menu.
        (await adminVaultActions(player, staffDialogs, owner.username)).click('Place Block');
        (await dialogTitled(staffDialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await rightClick(player, x + 2, GROUND, z + 2);
        await expect(player).toHaveReceivedMessage('Vault placed.');
        await expectVaults(owner, 0);

        // Vaulting it again gives it back to the owner: the lock on the placed block is theirs.
        await captureMode(player);
        // Staff were told "Capture mode is on" once already, while setting up, so that wait
        // returns at once. A click can reach the server before the command that precedes it.
        await sleep(500);
        await rightClick(player, x + 2, FLOOR, z + 2);
        await expectVaults(owner, 1);
        expect(vaultCount(player)).toBe(0);
    });

test('after a placement the owner is taken back to the list while vaults remain, and told when none do',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        seedVaults(owner.bot.player.uuid, 1);
        const dialogs = new Dialogs(owner);

        await placeFirstVault(owner, dialogs, x + 2, z + 2);
        await expect(owner).toHaveReceivedMessage('placed.');
        const list = await dialogTitled(dialogs, 'Browse Vaults');
        expect(list.body).toContain('(1 vaults)');

        list.click(list.button('Vault #').label);
        (await dialogTitled(dialogs, 'Vault Action')).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await rightClick(owner, x + 3, GROUND, z + 2);
        await expect(owner).toHaveReceivedMessage('That was your last vault.');
        expect(vaultCount(owner)).toBe(0);
    });

test('a vault with no items is placed as an empty chest',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z } = freshSpot();
        await operators(server, player);
        await standAt(server, player, x, z);
        seedVaults(player.bot.player.uuid, 1);

        await placeFirstVault(player, new Dialogs(player), x + 2, z + 2);

        await expect(player).toHaveReceivedMessage('Vault placed.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'empty-vault-placed');
        await server.execute(`execute unless items block ${x + 2} ${FLOOR} ${z + 2} container.* * run say placed-chest-is-empty`);
        await expect(server).toHaveReceivedMessage('placed-chest-is-empty');
    });

test('a vault whose stored block no longer exists, or whose block state does not parse, is still placed',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z } = freshSpot();
        await operators(server, player);
        await standAt(server, player, x, z);
        const owner = player.bot.player.uuid;
        const dialogs = new Dialogs(player);

        seedVaults(owner, 1);
        // An item, not a block: what an old version could store.
        sql(`UPDATE Vault SET material = 'DIAMOND' WHERE ownerUuid = '${owner}'`);
        await placeFirstVault(player, dialogs, x + 2, z + 2);
        await expect(player).toHaveReceivedMessage('Vault placed.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'item-material-placed-as-chest');

        seedVaults(owner, 1);
        sql(`UPDATE Vault SET blockData = 'minecraft:chest[facing=sideways]' WHERE ownerUuid = '${owner}'`);
        await placeFirstVault(player, dialogs, x + 3, z + 4);
        await expect(player).toHaveReceivedMessage('Vault placed.');
        await expectBlock(server, x + 3, FLOOR, z + 4, 'chest', 'bad-state-placed-as-chest');
        expect(query(`SELECT COUNT(*) FROM Vault WHERE ownerUuid = '${owner}'`)).toEqual(['0']);
    });

test('a vault edited to hold more than its block can take drops the rest at the block when placed',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = freshSpot();
        await operators(server, player, owner);
        await standAt(server, player, x, z);
        await standAt(server, owner, x, z + 1);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z} minecraft:hopper`);
        for (let slot = 0; slot < 5; slot++) {
            await server.execute(`minecraft:item replace block ${x + 2} ${FLOOR} ${z} container.${slot} with minecraft:cobblestone 64`);
        }
        await lock(owner, x + 2, z);
        await captureMode(player);
        await rightClick(player, x + 2, FLOOR, z);
        await expect(player).toHaveReceivedMessage('Vaulted.');

        // The edit view has nine slots; a hopper has five. The owner adds a sixth stack.
        const dialogs = new Dialogs(owner);
        await server.execute(`minecraft:item replace entity ${owner.username} hotbar.0 with minecraft:emerald 11`);
        (await ownVaultActions(owner, dialogs)).click('Open Inventory', { ACTION: 'edit' });
        const window = await openWindow(owner);
        const hotbarStart = window.slots.length - 9;
        await owner.bot.clickWindow(hotbarStart, 0, 1);
        await sleep(300);
        owner.bot.closeWindow(window);
        await sleep(800);

        (await dialogTitled(dialogs, 'Vault Action')).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await rightClick(owner, x + 2, GROUND, z + 3);
        await expect(owner).toHaveReceivedMessage('Vault placed.');

        await expectBlock(server, x + 2, FLOOR, z + 3, 'hopper', 'hopper-back');
        await expectItem(server, x + 2, FLOOR, z + 3, 4, 'cobblestone', 'hopper-full');
        // The emeralds did not fit and were not lost: they lie at the block.
        await server.execute(`execute if entity @e[type=minecraft:item,x=${x + 2},y=${FLOOR},z=${z + 3},distance=..3,nbt={Item:{id:"minecraft:emerald"}}] run say surplus-dropped-at-the-block`);
        await expect(server).toHaveReceivedMessage('surplus-dropped-at-the-block');
    });

test('the owner and staff placing one vault at the same moment place it once',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        const ownerDialogs = new Dialogs(owner);
        const staffDialogs = new Dialogs(player);
        (await ownVaultActions(owner, ownerDialogs)).click('Place Block');
        (await dialogTitled(ownerDialogs, 'Vault Placement')).click('Start Placement');
        (await adminVaultActions(player, staffDialogs, owner.username)).click('Place Block');
        (await dialogTitled(staffDialogs, 'Vault Placement')).click('Start Placement');
        await sleep(400);

        await Promise.all([rightClick(owner, x + 2, GROUND, z + 2), rightClick(player, x + 4, GROUND, z + 2)]);
        await sleep(2500);

        // One of the two spots has the chest with the items; the other has nothing.
        await server.execute(`execute if block ${x + 2} ${FLOOR} ${z + 2} minecraft:chest unless block ${x + 4} ${FLOOR} ${z + 2} minecraft:chest run say placed-once`);
        await server.execute(`execute if block ${x + 4} ${FLOOR} ${z + 2} minecraft:chest unless block ${x + 2} ${FLOOR} ${z + 2} minecraft:chest run say placed-once`);
        await expect(server).toHaveReceivedMessage('placed-once');
        expect(vaultCount(owner)).toBe(0);
    });

test('a vault open for editing cannot be placed until the editor closes it',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        const ownerDialogs = new Dialogs(owner);
        const staffDialogs = new Dialogs(player);
        (await ownVaultActions(owner, ownerDialogs)).click('Open Inventory', { ACTION: 'edit' });
        const window = await openWindow(owner);

        (await adminVaultActions(player, staffDialogs, owner.username)).click('Place Block');
        (await dialogTitled(staffDialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await rightClick(player, x + 2, GROUND, z + 2);
        await expect(player).toHaveReceivedMessage('Someone else has that vault open');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'not-placed-while-edited');

        owner.bot.closeWindow(window);
        await sleep(600);
        expect(vaultCount(owner)).toBe(1);
    });

// Place all: the button on the list that places one vault with each right-click.

/** Staff at a fresh spot with this many empty vaults of their own, the second of them a barrel. */
async function withSeededVaults(server: any, player: any, count: number): Promise<{ x: number; z: number; owner: string }> {
    const { x, z } = freshSpot();
    await operators(server, player);
    await standAt(server, player, x, z);
    const owner = player.bot.player.uuid;
    seedVaults(owner, count);
    sql(`UPDATE Vault SET material = 'BARREL' WHERE ownerUuid = '${owner}' AND x = 1`);
    return { x, z, owner };
}

/** The x each of the owner's stored vaults was seeded with, in list order: 0 is the oldest. */
function storedVaults(owner: string): string[] {
    return query(`SELECT x FROM Vault WHERE ownerUuid = '${owner}' ORDER BY createdTime`);
}

test('Place all places one vault with each right-click, oldest first, and opens no dialog in between',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 3);
        const dialogs = new Dialogs(player);
        const bars = new ActionBars(player);
        await placeAllMode(player, dialogs, bars);

        await rightClick(player, x + 2, GROUND, z + 2);
        await bars.next('Stored: 2');
        await rightClick(player, x + 3, GROUND, z + 2);
        await bars.next('Stored: 1');
        expect(await dialogShown(dialogs, 800)).toBe(false);
        await rightClick(player, x + 4, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('That was your last vault.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'first-vault-first');
        await expectBlock(server, x + 3, FLOOR, z + 2, 'barrel', 'second-vault-second');
        await expectBlock(server, x + 4, FLOOR, z + 2, 'chest', 'third-vault-third');
        expect(storedVaults(owner)).toEqual([]);
        expect(await dialogShown(dialogs, 800)).toBe(false);

        // The mode is over: another click places nothing and is an ordinary click again.
        await rightClick(player, x + 5, GROUND, z + 2);
        await sleep(800);
        await expectBlock(server, x + 5, FLOOR, z + 2, 'air', 'mode-ended-with-the-last-vault');
    });

test('a left-click stops Place all, says how many vaults are stored and leaves them stored',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 3);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);
        await rightClick(player, x + 2, GROUND, z + 2);
        await bars.next('Stored: 2');
        // Past the moment in which a left-click counts as an echo of the right-click.
        await sleep(300);

        await leftClick(player, x, GROUND, z + 3);
        await expect(player).toHaveReceivedMessage('Stopped placing. Vaults still in storage: 2.');

        await rightClick(player, x + 3, GROUND, z + 2);
        await sleep(1200);
        await expectBlock(server, x + 3, FLOOR, z + 2, 'air', 'nothing-placed-after-stop');
        expect(storedVaults(owner)).toEqual(['1', '2']);
    });

test('Place all started on a later page leaves the earlier pages stored',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 22);
        const dialogs = new Dialogs(player);
        const bars = new ActionBars(player);
        player.chat('/vault');
        (await dialogTitled(dialogs, 'Vault Storage')).click('Browse Vaults');
        (await dialogTitled(dialogs, 'Browse Vaults')).click('Next');
        (await dialogTitled(dialogs, 'Browse Vaults')).click('Place all');
        await bars.next('Stored: 22');

        await rightClick(player, x + 2, GROUND, z + 2);
        await bars.next('Stored: 21');
        await rightClick(player, x + 3, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('That was the last vault on the list.');
        await expect(player).toHaveReceivedMessage('Vaults still in storage: 20.');
        // Page two held the vaults seeded twenty-first and twenty-second.
        expect(storedVaults(owner)).toHaveLength(20);
        expect(storedVaults(owner)).not.toContain('20');
        expect(storedVaults(owner)).not.toContain('21');
    });

test('Place all skips a vault that is in use and places the one after it',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);
        // Someone takes the first vault after the mode has read it.
        sql(`UPDATE Vault SET claimToken = UUID() WHERE ownerUuid = '${owner}' AND x = 0`);

        await rightClick(player, x + 2, GROUND, z + 2);
        await expect(player).toHaveReceivedMessage('A vault was skipped because it is in use.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'in-use-vault-not-placed');
        await bars.next('Barrel');
        await rightClick(player, x + 3, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('That was the last vault on the list.');
        await expectBlock(server, x + 3, FLOOR, z + 2, 'barrel', 'the-vault-after-it-placed');
        expect(storedVaults(owner)).toEqual(['0']);
        sql(`UPDATE Vault SET claimToken = NULL WHERE ownerUuid = '${owner}'`);
    });

test('a second right-click while Place all is in its database step places one vault, not two',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);

        holdVaultTables(3);
        await sleep(500);
        await rightClick(player, x + 2, GROUND, z + 2);
        await rightClick(player, x + 3, GROUND, z + 2);
        await rightClick(player, x + 4, GROUND, z + 2);

        expect(await bars.next('Working...')).toContain('Working...');
        await bars.next('Stored: 1', 10000);
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'first-click-placed');
        await expectBlock(server, x + 3, FLOOR, z + 2, 'air', 'second-click-ignored');
        await expectBlock(server, x + 4, FLOOR, z + 2, 'air', 'third-click-ignored');
        expect(storedVaults(owner)).toEqual(['1']);

        // The ignored clicks did not move the queue on: the second vault, a barrel, is next.
        await rightClick(player, x + 5, GROUND, z + 2);
        await expect(player).toHaveReceivedMessage('That was your last vault.');
        await expectBlock(server, x + 5, FLOOR, z + 2, 'barrel', 'queue-not-moved-by-ignored-clicks');
    });

test('a spot Place all cannot use keeps the same vault for the next right-click',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z + 2} minecraft:stone`);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);

        await rightClick(player, x + 2, GROUND, z + 2);
        await expect(player).toHaveReceivedMessage('already a block there');
        expect(storedVaults(owner)).toEqual(['0', '1']);

        await rightClick(player, x + 3, GROUND, z + 2);
        await bars.next('Stored: 1');
        // The first vault is a chest, the second a barrel: the chest was still next.
        await expectBlock(server, x + 3, FLOOR, z + 2, 'chest', 'same-vault-after-a-refusal');
        expect(storedVaults(owner)).toEqual(['1']);
    });

test('land a player may not use refuses Place all there, keeps the vault and leaves the mode on',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);
        // An ordinary player on land that is nobody's may not place there.
        await ordinary(server, player, [MENU]);

        await rightClick(player, x + 2, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('You can\'t place a vault here.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'not-placed-on-land-not-theirs');
        expect(storedVaults(owner)).toEqual(['0', '1']);
        // Still in the mode, with the same vault next.
        expect(await bars.next('Stored: 2')).toContain('Chest from 0, 64, 0');
    });

test('a left-click on the heels of a refused right-click does not stop Place all',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);
        await ordinary(server, player, [MENU]);

        await rightClickWithEcho(player, x + 2, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('You can\'t place a vault here.');
        expect(await bars.next('Stored: 2')).toContain('Chest from 0, 64, 0');
        expect(storedVaults(owner)).toEqual(['0', '1']);
    });

test('Place all leaves what is in the off hand alone',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z } = await withSeededVaults(server, player, 2);
        await server.execute(`minecraft:item replace entity ${player.username} weapon.offhand with minecraft:torch 5`);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);

        await rightClickBothHands(player, x + 2, GROUND, z + 2);

        await bars.next('Stored: 1');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'vault-placed-not-the-torch');
        await server.execute(`execute if items entity ${player.username} weapon.offhand minecraft:torch[minecraft:count=5] run say no-torch-used`);
        await expect(server).toHaveReceivedMessage('no-torch-used');
    });

test('Start Placement leaves what is in the off hand alone',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        await server.execute(`minecraft:item replace entity ${owner.username} weapon.offhand with minecraft:torch 5`);
        const dialogs = new Dialogs(owner);
        (await ownVaultActions(owner, dialogs)).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);

        await rightClickBothHands(owner, x + 2, GROUND, z + 2);

        await expect(owner).toHaveReceivedMessage('Vault placed.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'chest', 'vault-placed-not-the-off-hand');
        await server.execute(`execute if items entity ${owner.username} weapon.offhand minecraft:torch[minecraft:count=5] run say off-hand-untouched`);
        await expect(server).toHaveReceivedMessage('off-hand-untouched');
    });

test('a vault with an item that cannot be read puts nothing in the world, however often it is tried',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = await vaultFor(server, player, owner);
        // The diamonds in slot 0 can still be read; what was in slot 13 cannot.
        sql(`UPDATE VaultItem SET item = 'not an item' WHERE slot = 13 AND vaultUuid IN (SELECT uuid FROM Vault WHERE ownerUuid = '${owner.bot.player.uuid}')`);
        const bars = new ActionBars(owner);
        await placeAllMode(owner, new Dialogs(owner), bars);

        await rightClick(owner, x + 2, GROUND, z + 2);
        await expect(owner).toHaveReceivedMessage('The vault could not be placed.');
        await bars.next('Stored: 1');
        await rightClick(owner, x + 3, GROUND, z + 2);
        await sleep(1000);

        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'no-copy-at-the-first-spot');
        await expectBlock(server, x + 3, FLOOR, z + 2, 'air', 'no-copy-at-the-second-spot');
        expect(vaultCount(owner)).toBe(1);
    });

test('Place all does not place a vault that has been transferred to someone else',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const other = await createPlayer();
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        const bars = new ActionBars(player);
        await placeAllMode(player, new Dialogs(player), bars);
        const [vault] = query(`SELECT uuid FROM Vault WHERE ownerUuid = '${owner}' AND x = 0`);
        await server.execute(`vault transfer ${vault} ${other.username}`);
        await expectVaults(other, 1);

        await rightClick(player, x + 2, GROUND, z + 2);

        // On to the owner's next vault, with nothing placed.
        expect(await bars.next('Stored: 1')).toContain('Barrel');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'someone-elses-vault-not-placed');
        expect(query(`SELECT claimToken IS NULL FROM Vault WHERE ownerUuid = '${other.bot.player.uuid}'`)).toEqual(['1']);
    });

test('a placement that fails after Place all was stopped is still reported',
    { requires: { consoleOutput: 'full' } }, async ({ player, server }) => {
        const { x, z, owner } = await withSeededVaults(server, player, 2);
        await server.execute(`setblock ${x + 2} ${FLOOR} ${z + 2} minecraft:stone`);
        await placeAllMode(player, new Dialogs(player), new ActionBars(player));

        holdVaultTables(3);
        await sleep(500);
        await rightClick(player, x + 2, GROUND, z + 2);
        await sleep(300);
        await leftClick(player, x, GROUND, z + 3);

        await expect(player).toHaveReceivedMessage('Stopped placing.');
        await expect(player).toHaveReceivedMessage('already a block there');
        expect(storedVaults(owner)).toEqual(['0', '1']);
    });
