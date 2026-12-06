import { expect, test } from '@plugwright/runner';
import { query, seedVaults } from './database.js';
import { Dialogs } from './dialogs.js';
import { MENU, operators, ordinary } from './players.js';
import { ActionBars, dialogTitled, expectVaults } from './vaults.js';
import { freshSpot, GROUND, rightClick, standAt } from './world.js';

// The vault list shows a page at a time, however many vaults there are.

test('an owner with more vaults than fit on a page pages through them', async ({ player, server }) => {
    await server.execute(`op ${player.username}`);
    seedVaults(player.bot.player.uuid, 45);
    const dialogs = new Dialogs(player);

    player.chat('/vault');
    (await dialogTitled(dialogs, 'Vault Storage')).click('Browse Vaults');
    const first = await dialogTitled(dialogs, 'Browse Vaults');
    expect(first.body).toContain('Page 1 / 3 (45 vaults)');
    first.button('Vault #1');
    first.button('Vault #20');
    expect(first.buttons.filter((button) => button.label.includes('Vault #'))).toHaveLength(20);
    expect(first.buttons.some((button) => button.label.includes('Prev'))).toBe(false);
    first.click('Next');

    const second = await dialogTitled(dialogs, 'Browse Vaults');
    expect(second.body).toContain('Page 2 / 3 (45 vaults)');
    second.button('Vault #21');
    second.click('Next');

    const third = await dialogTitled(dialogs, 'Browse Vaults');
    expect(third.body).toContain('Page 3 / 3 (45 vaults)');
    expect(third.buttons.filter((button) => button.label.includes('Vault #'))).toHaveLength(5);
    third.button('Vault #45');
    expect(third.buttons.some((button) => button.label.includes('Next'))).toBe(false);
    third.click('Prev');
    expect((await dialogTitled(dialogs, 'Browse Vaults')).body).toContain('Page 2 / 3');
});

test('an admin searches the list by owner name', async ({ player, createPlayer, server }) => {
    const owner = await createPlayer();
    await server.execute(`op ${player.username}`);
    seedVaults(owner.bot.player.uuid, 3);
    const dialogs = new Dialogs(player);

    player.chat('/vault admin');
    (await dialogTitled(dialogs, 'Vault Storage')).click('Browse Vaults');
    (await dialogTitled(dialogs, 'Browse Vaults')).click('Search', { QUERY: owner.username });
    const found = await dialogTitled(dialogs, 'Browse Vaults');
    expect(found.body).toContain('(3 vaults)');
    found.button(`${owner.username}'s Vault #1`);

    found.click('Search', { QUERY: 'nobody_by_this_name' });
    expect((await dialogTitled(dialogs, 'Browse Vaults')).body).toContain('No vaults found.');
});

test('Place all is on the list only for a player who may place vaults',
    async ({ player, createPlayer, server }) => {
        const placer = await createPlayer();
        seedVaults(player.bot.player.uuid, 2);
        seedVaults(placer.bot.player.uuid, 2);
        // Placing is allowed by default, so the one who may not has it taken away.
        await server.execute(`lp user ${player.username} permission set vaultstorage.action.place false`);
        await ordinary(server, player, [MENU]);
        await ordinary(server, placer, [MENU]);
        const dialogs = new Dialogs(player);
        const placerDialogs = new Dialogs(placer);

        player.chat('/vault');
        (await dialogTitled(dialogs, 'Vault Storage')).click('Browse Vaults');
        const without = await dialogTitled(dialogs, 'Browse Vaults');
        expect(without.buttons.some((button) => button.label.includes('Place all'))).toBe(false);

        placer.chat('/vault');
        (await dialogTitled(placerDialogs, 'Vault Storage')).click('Browse Vaults');
        const withIt = await dialogTitled(placerDialogs, 'Browse Vaults');
        // After the vaults, before Back.
        expect(withIt.buttons.map((button) => button.label).slice(-2)).toEqual(['Place all', 'Back']);
    });

test('staff get Place all only once the list is one owner\'s, and it places only that owner\'s vaults',
    { requires: { consoleOutput: 'full' } }, async ({ player, createPlayer, server }) => {
        const owner = await createPlayer();
        const { x, z } = freshSpot();
        await operators(server, player);
        await standAt(server, player, x, z);
        seedVaults(owner.bot.player.uuid, 2);
        seedVaults(player.bot.player.uuid, 1);
        const dialogs = new Dialogs(player);
        const bars = new ActionBars(player);

        player.chat('/vault admin');
        (await dialogTitled(dialogs, 'Vault Storage')).click('Browse Vaults');
        const everyone = await dialogTitled(dialogs, 'Browse Vaults');
        expect(everyone.buttons.some((button) => button.label.includes('Place all'))).toBe(false);

        everyone.click('Search', { QUERY: owner.username });
        (await dialogTitled(dialogs, 'Browse Vaults')).click('Place all');
        await bars.next('Stored: 2');
        await rightClick(player, x + 2, GROUND, z + 2);
        await bars.next('Stored: 1');
        await rightClick(player, x + 3, GROUND, z + 2);

        await expect(player).toHaveReceivedMessage('That was your last vault.');
        await expectVaults(owner, 0);
        // The mode ended with the owner's last vault; the staff member's own is untouched.
        expect(query(`SELECT COUNT(*) FROM Vault WHERE ownerUuid = '${player.bot.player.uuid}'`)).toEqual(['1']);
    });
