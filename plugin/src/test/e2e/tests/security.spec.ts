import { expect, sleep, test, type PlayerWrapper } from '@plugwright/runner';
import { query } from './database.js';
import { Dialogs } from './dialogs.js';
import { MENU, ordinary } from './players.js';
import { adminVaultActions, dialogTitled, expectVaults, ownVaultActions, vaultFor, vaultItemCount } from './vaults.js';
import { expectBlock, FLOOR, GROUND, rightClick } from './world.js';

// What a client could send that the menus never offer. A dialog's answer comes from the
// client, so a modified client can put anything in it.

test('an ordinary player\'s action menu offers view only, and no delete',
    async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        await vaultFor(server, player, owner);
        await ordinary(server, owner, [MENU]);
        const dialogs = new Dialogs(owner);

        const actions = await ownVaultActions(owner, dialogs);

        expect(actions.buttons.some((button) => button.label.includes('Delete'))).toBe(false);
        actions.button('Open Inventory');
        actions.button('Place Block');
    });

test('a forged "edit" answer from a player who may only view does not let them take items',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        await vaultFor(server, player, owner);
        await ordinary(server, owner, [MENU]);
        const dialogs = new Dialogs(owner);

        (await ownVaultActions(owner, dialogs)).click('Open Inventory', { ACTION: 'edit' });
        await sleep(1500);
        const window = (owner.bot as any).currentWindow;
        if (window) {
            await owner.bot.clickWindow(0, 0, 1).catch(() => undefined);
            await sleep(300);
            owner.bot.closeWindow(window);
            await sleep(500);
        }

        await server.execute(`execute unless items entity ${owner.username} container.* minecraft:diamond run say forged-edit-took-nothing`);
        await expect(server).toHaveReceivedMessage('forged-edit-took-nothing');
        const ownerUuid = owner.bot.player.uuid;
        expect(query(`SELECT COUNT(*) FROM VaultItem i JOIN Vault v ON v.uuid = i.vaultUuid WHERE v.ownerUuid = '${ownerUuid}'`))
            .toEqual(['2']);
    });

test('a forged "copy" answer from a player who may only view gives them no copies',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        await vaultFor(server, player, owner);
        await ordinary(server, owner, [MENU]);
        const dialogs = new Dialogs(owner);

        (await ownVaultActions(owner, dialogs)).click('Open Inventory', { ACTION: 'copy' });
        await sleep(1500);
        const window = (owner.bot as any).currentWindow;
        if (window) {
            await owner.bot.clickWindow(0, 0, 0).catch(() => undefined);
            await sleep(300);
            owner.bot.closeWindow(window);
            await sleep(300);
        }

        await server.execute(`execute unless items entity ${owner.username} container.* minecraft:diamond run say forged-copy-gave-nothing`);
        await expect(server).toHaveReceivedMessage('forged-copy-gave-nothing');
    });

test('a forged answer that is no action at all opens the vault to view, not to edit',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        await vaultFor(server, player, owner);
        const dialogs = new Dialogs(owner);

        (await ownVaultActions(owner, dialogs)).click('Open Inventory', { ACTION: 'steal' });
        await sleep(1500);
        const window = (owner.bot as any).currentWindow;
        expect(window).not.toBeNull();
        await owner.bot.clickWindow(0, 0, 1).catch(() => undefined);
        await sleep(300);
        owner.bot.closeWindow(window);

        await server.execute(`execute unless items entity ${owner.username} container.* minecraft:diamond run say nonsense-action-took-nothing`);
        await expect(server).toHaveReceivedMessage('nonsense-action-took-nothing');
    });

test('a player who loses the place permission after opening the menu cannot place, and is no longer offered it',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        await vaultFor(server, player, owner);
        await ordinary(server, owner, [MENU]);
        const dialogs = new Dialogs(owner);
        const actions = await ownVaultActions(owner, dialogs);
        expect(actions.buttons.some((button) => button.label.includes('Place Block'))).toBe(true);

        await server.execute(`lp user ${owner.username} permission set vaultstorage.action.place false`);
        await sleep(700);
        // The menu on screen is older than the permission: its button is checked at the click.
        actions.click('Place Block');

        await expect(owner).toHaveReceivedMessage('You don\'t have permission.');
        const ownerUuid = owner.bot.player.uuid;
        expect(query(`SELECT COUNT(*) FROM Vault WHERE ownerUuid = '${ownerUuid}'`)).toEqual(['1']);
        // Opened again, the menu lists only what the player may do.
        const reopened = await ownVaultActions(owner, dialogs);
        expect(reopened.buttons.some((button) => button.label.includes('Place Block'))).toBe(false);
    });

// A menu stays on the client while the world moves on. These vaults are transferred while a
// player still has the old owner's menu in front of them.

/** Staff give the owner's only vault to someone else. */
async function transferAway(server: any, owner: PlayerWrapper, to: PlayerWrapper): Promise<void> {
    const [vault] = query(`SELECT uuid FROM Vault WHERE ownerUuid = '${owner.bot.player.uuid}'`);
    await server.execute(`vault transfer ${vault} ${to.username}`);
    await expectVaults(to, 1);
}

/** The vault is whole, its new owner's, and nobody holds it. */
function expectUntouched(to: PlayerWrapper): void {
    expect(vaultItemCount(to)).toBe(2);
    expect(query(`SELECT claimToken IS NULL FROM Vault WHERE ownerUuid = '${to.bot.player.uuid}'`)).toEqual(['1']);
}

for (const action of ['edit', 'view', 'copy']) {
    test(`a vault transferred while its old owner has its menu open is not opened for them to ${action}`,
        async ({ player, createPlayer, server }) => {
            const [owner, to] = await Promise.all([createPlayer(), createPlayer()]);
            await vaultFor(server, player, owner);
            const actions = await ownVaultActions(owner, new Dialogs(owner));
            await transferAway(server, owner, to);

            actions.click('Open Inventory', { ACTION: action });

            await expect(owner).toHaveReceivedMessage('It has been placed, deleted or transferred.');
            await sleep(500);
            expect((owner.bot as any).currentWindow ?? null).toBe(null);
            expectUntouched(to);
        });
}

test('a vault transferred during Start Placement is not placed, and its old owner is taken to their list',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const [owner, to] = await Promise.all([createPlayer(), createPlayer()]);
        const { x, z } = await vaultFor(server, player, owner);
        const dialogs = new Dialogs(owner);
        (await ownVaultActions(owner, dialogs)).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await transferAway(server, owner, to);

        await rightClick(owner, x + 2, GROUND, z + 2);

        // Not back to the vault's own menu: the vault is someone else's.
        const list = await dialogTitled(dialogs, 'Browse Vaults');
        expect(list.buttons.some((button) => button.label.includes('Vault #'))).toBe(false);
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'transferred-vault-not-placed');
        expectUntouched(to);
    });

test('a vault staff found by its owner\'s name and that was transferred since is not placed for the new owner',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const [owner, to] = await Promise.all([createPlayer(), createPlayer()]);
        const { x, z } = await vaultFor(server, player, owner);
        const dialogs = new Dialogs(player);
        (await adminVaultActions(player, dialogs, owner.username)).click('Place Block');
        (await dialogTitled(dialogs, 'Vault Placement')).click('Start Placement');
        await sleep(300);
        await transferAway(server, owner, to);

        await rightClick(player, x + 2, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('It has been placed, deleted or transferred.');
        await expectBlock(server, x + 2, FLOOR, z + 2, 'air', 'staff-did-not-place-it');
        expectUntouched(to);
    });

test('a vault transferred while staff are asked to confirm its delete is not deleted',
    async ({ player, createPlayer, server }) => {
        const [owner, to] = await Promise.all([createPlayer(), createPlayer()]);
        await vaultFor(server, player, owner);
        const dialogs = new Dialogs(player);
        (await adminVaultActions(player, dialogs, owner.username)).click('Delete');
        const confirm = await dialogs.next();
        await transferAway(server, owner, to);

        confirm.click('Delete');

        await expect(player).toHaveReceivedMessage('It has been placed, deleted or transferred.');
        expectUntouched(to);
    });
