package world.bentobox.deathchest.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import world.bentobox.bentobox.api.commands.CompositeCommand;
import world.bentobox.bentobox.api.panels.Panel;
import world.bentobox.bentobox.api.panels.PanelItem;
import world.bentobox.bentobox.api.panels.builders.PagedPanelBuilder;
import world.bentobox.bentobox.api.user.User;
import world.bentobox.bentobox.managers.CommandsManager;
import world.bentobox.deathchest.CommonTestSetup;
import world.bentobox.deathchest.DeathChest;
import world.bentobox.deathchest.Settings;
import world.bentobox.deathchest.data.DeathChestManager;
import world.bentobox.deathchest.data.DeathChestRecord;

/**
 * Tests the death chest panel: one icon per chest, and clicks that find the chest again by id.
 */
class DeathChestPanelTest extends CommonTestSetup {

    @Mock
    private CompositeCommand parent;
    @Mock
    private User user;
    @Mock
    private DeathChest addon;
    @Mock
    private DeathChestManager manager;

    private DeathChestCommand command;
    private DeathChestRecord physical;
    private DeathChestRecord virtual;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        CommandsManager cm = mock(CommandsManager.class);
        when(plugin.getCommandsManager()).thenReturn(cm);
        when(addon.getSettings()).thenReturn(new Settings());
        when(addon.getManager()).thenReturn(manager);
        when(addon.getPlugin()).thenReturn(plugin);
        when(manager.getChestMaterial()).thenReturn(Material.CHEST);
        when(manager.readItems(any())).thenReturn(new ArrayList<>());

        World gameWorld = mock(World.class);
        when(gameWorld.getName()).thenReturn("bskyblock_world");
        when(gameWorld.getEnvironment()).thenReturn(World.Environment.NORMAL);

        when(user.getUniqueId()).thenReturn(uuid);
        when(user.getPlayer()).thenReturn(mockPlayer);
        when(user.hasPermission(anyString())).thenReturn(true);
        when(user.getTranslation(any())).thenAnswer(i -> i.getArgument(0, String.class));
        when(user.getTranslation(anyString(), any(String[].class))).thenAnswer(i -> i.getArgument(0, String.class));
        User.setPlugin(plugin);
        when(parent.getSubCommandAliases()).thenReturn(new HashMap<>());
        when(parent.getWorld()).thenReturn(world);
        when(parent.getTopLabel()).thenReturn("is");

        physical = new DeathChestRecord();
        physical.setOwnerUUID(uuid);
        physical.setChestLoc(new Location(gameWorld, 1, 70, 2));
        virtual = new DeathChestRecord();
        virtual.setOwnerUUID(uuid);

        command = new DeathChestCommand(addon, parent);
    }

    private PagedPanelBuilder builder(List<DeathChestRecord> chests) {
        return new DeathChestPanel(command, addon, user, chests).builder();
    }

    private void click(PanelItem item, ClickType type) {
        item.getClickHandler().orElseThrow().onClick(mock(Panel.class), user, type, 0);
    }

    @Test
    void testOneIconPerChest() {
        PagedPanelBuilder b = builder(List.of(physical, virtual));
        assertEquals(2, b.getItems().size());
        assertEquals(2, b.getRows(), "One row of chests and the page buttons row");
        assertEquals("deathchest.panel.title", b.getName());
    }

    @Test
    void testSizeGrowsWithTheChestsThenMorePages() {
        List<DeathChestRecord> many = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            many.add(virtual);
        }
        assertEquals(3, builder(many.subList(0, 10)).getRows());
        PagedPanelBuilder b = builder(many);
        assertEquals(6, b.getRows());
        assertEquals(60, b.getItems().size(), "No chest is left out");
        assertEquals(2, b.getPageCount());
    }

    @Test
    void testVirtualChestUsesADifferentIcon() {
        PagedPanelBuilder b = builder(List.of(physical, virtual));
        assertEquals(Material.CHEST, b.getItems().get(0).getItem().getType());
        assertEquals(Material.ENDER_CHEST, b.getItems().get(1).getItem().getType());
    }

    @Test
    void testLoreOffersOnlyWhatTheChestCanDo() {
        when(manager.readItems(virtual)).thenReturn(new ArrayList<>(List.of(new ItemStack(Material.DIRT))));
        PagedPanelBuilder b = builder(List.of(physical, virtual));

        List<String> placed = b.getItems().get(0).getDescription();
        assertTrue(placed.contains("deathchest.panel.click-teleport"));
        assertFalse(placed.contains("deathchest.panel.click-claim"), "Nothing is held for a placed chest");

        List<String> held = b.getItems().get(1).getDescription();
        assertTrue(held.contains("deathchest.panel.held"));
        assertTrue(held.contains("deathchest.panel.click-claim"));
        assertFalse(held.contains("deathchest.panel.click-teleport"), "A virtual chest has nowhere to go");
    }

    @Test
    void testLeftClickClaims() {
        when(manager.getChests(uuid)).thenReturn(List.of(physical, virtual));
        PanelItem item = builder(List.of(physical, virtual)).getItems().get(1);

        click(item, ClickType.LEFT);

        verify(user).closeInventory();
        verify(manager).claim(mockPlayer, virtual);
    }

    @Test
    void testRightClickTeleports() {
        when(manager.getChests(uuid)).thenReturn(List.of(virtual));
        PanelItem item = builder(List.of(virtual)).getItems().get(0);

        click(item, ClickType.RIGHT);

        // Same checks as the tp command: a virtual chest has no block to visit
        verify(user).sendMessage("deathchest.commands.player.no-block-to-visit");
        verify(manager, never()).claim(any(), any());
    }

    @Test
    void testClickOnAChestThatHasGone() {
        PanelItem item = builder(List.of(physical, virtual)).getItems().get(1);
        // The virtual chest was claimed or expired after the panel opened
        when(manager.getChests(uuid)).thenReturn(List.of(physical));

        click(item, ClickType.LEFT);

        verify(user).sendMessage("deathchest.panel.gone");
        verify(manager, never()).claim(any(), any());
    }

    @Test
    void testTeleportLineOnlyWhenAllowed() {
        when(user.hasPermission(anyString())).thenReturn(false);
        assertFalse(builder(List.of(physical)).getItems().get(0).getDescription().contains("deathchest.panel.click-teleport"));

        when(user.hasPermission(anyString())).thenReturn(true);
        Settings off = new Settings();
        off.setAllowTeleport(false);
        when(addon.getSettings()).thenReturn(off);
        assertFalse(builder(List.of(physical)).getItems().get(0).getDescription().contains("deathchest.panel.click-teleport"));
    }
}
