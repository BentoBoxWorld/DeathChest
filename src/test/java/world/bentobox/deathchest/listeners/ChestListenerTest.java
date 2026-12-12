package world.bentobox.deathchest.listeners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Entity;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import com.google.common.collect.ImmutableSet;

import world.bentobox.bentobox.api.flags.Flag;
import world.bentobox.bentobox.api.user.User;
import world.bentobox.deathchest.CommonTestSetup;
import world.bentobox.deathchest.DeathChest;
import world.bentobox.deathchest.Settings;
import world.bentobox.deathchest.data.DeathChestManager;
import world.bentobox.deathchest.data.DeathChestRecord;

/**
 * Tests death chest protection: who may open or break one, and that explosions leave them alone.
 */
class ChestListenerTest extends CommonTestSetup {

    @Mock
    private DeathChest addon;
    @Mock
    private DeathChestManager manager;
    @Mock
    private Block chestBlock;

    private Settings settings;
    private ChestListener listener;
    private DeathChestRecord chest;
    private World gameWorld;
    private Location chestLocation;
    private Flag accessFlag;

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        settings = new Settings();
        when(addon.getSettings()).thenReturn(settings);
        when(addon.getManager()).thenReturn(manager);
        when(addon.getIslands()).thenReturn(im);
        accessFlag = mock(Flag.class);
        when(addon.getAccessFlag()).thenReturn(accessFlag);

        gameWorld = mock(World.class);
        when(gameWorld.getName()).thenReturn("bskyblock_world");
        chestLocation = new Location(gameWorld, 5, 70, 5);
        when(chestBlock.getLocation()).thenReturn(chestLocation);
        when(chestBlock.getWorld()).thenReturn(gameWorld);
        when(chestBlock.getType()).thenReturn(Material.CHEST);

        chest = new DeathChestRecord();
        chest.setOwnerUUID(uuid);
        chest.setOwnerName("tastybento");
        when(manager.getChestAt(any(Location.class))).thenReturn(Optional.of(chest));

        when(island.getMemberSet()).thenReturn(ImmutableSet.of(uuid));
        when(im.getIslandAt(any(Location.class))).thenReturn(Optional.of(island));

        listener = new ChestListener(addon);
    }

    private PlayerInteractEvent interact() {
        return new PlayerInteractEvent(mockPlayer, Action.RIGHT_CLICK_BLOCK, null, chestBlock, BlockFace.UP);
    }

    @Test
    void testOwnerMayOpenAndGetsTheExperience() {
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertFalse(e.isCancelled());
        verify(manager).giveExperience(mockPlayer, chest);
    }

    @Test
    void testStrangerIsBlocked() {
        chest.setOwnerUUID(UUID.randomUUID());
        when(island.getMemberSet()).thenReturn(ImmutableSet.of());
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertTrue(e.isCancelled());
        verify(manager, never()).giveExperience(any(), any());
    }

    @Test
    void testPlayerMayOpenWhenIslandFlagAllows() {
        UUID owner = UUID.randomUUID();
        chest.setOwnerUUID(owner);
        chest.setChestLoc(chestLocation);
        when(island.getMemberSet()).thenReturn(ImmutableSet.of(owner, uuid));
        when(island.isAllowed(any(User.class), eq(accessFlag))).thenReturn(true);
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertFalse(e.isCancelled());
    }

    @Test
    void testChestOfAPlayerWhoLeftTheTeamIsNotOpenToIt() {
        UUID owner = UUID.randomUUID();
        chest.setOwnerUUID(owner);
        chest.setChestLoc(chestLocation);
        // The owner was kicked or left, so only the opener is still in the team
        when(island.getMemberSet()).thenReturn(ImmutableSet.of(uuid));
        when(island.isAllowed(any(User.class), eq(accessFlag))).thenReturn(true);
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertTrue(e.isCancelled());
    }

    @Test
    void testPlayerIsBlockedWhenIslandFlagDenies() {
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setChestLoc(chestLocation);
        when(island.isAllowed(any(User.class), eq(accessFlag))).thenReturn(false);
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertTrue(e.isCancelled());
    }

    @Test
    void testOnlyOwnerMayOpenChestOffAnyIsland() {
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setChestLoc(chestLocation);
        when(im.getIslandAt(any(Location.class))).thenReturn(Optional.empty());

        assertFalse(listener.canAccess(mockPlayer, chest));
    }

    @Test
    void testOwnerMayOpenEvenWhenIslandFlagDenies() {
        chest.setChestLoc(chestLocation);
        when(island.isAllowed(any(User.class), eq(accessFlag))).thenReturn(false);

        assertTrue(listener.canAccess(mockPlayer, chest));
    }

    @Test
    void testKillerMayLootWhenEnabled() {
        settings.setKillerCanLoot(true);
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setKillerUUID(uuid);
        chest.setChestLoc(chestLocation);
        when(im.getIslandAt(any(Location.class))).thenReturn(Optional.empty());

        assertTrue(listener.canAccess(mockPlayer, chest));
    }

    @Test
    void testKillerIsBlockedWhenDisabled() {
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setKillerUUID(uuid);
        chest.setChestLoc(chestLocation);
        when(im.getIslandAt(any(Location.class))).thenReturn(Optional.empty());

        assertFalse(listener.canAccess(mockPlayer, chest));
    }

    @Test
    void testOtherPlayerIsBlockedEvenWhenKillerMayLoot() {
        settings.setKillerCanLoot(true);
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setKillerUUID(UUID.randomUUID());
        chest.setChestLoc(chestLocation);
        when(im.getIslandAt(any(Location.class))).thenReturn(Optional.empty());

        assertFalse(listener.canAccess(mockPlayer, chest));
    }

    @Test
    void testOwnerMayOpenTheirChestEvenWhenIslandProtectionBlocksIt() {
        // The chest is at a PvP kill site on someone else's island, which stops visitors
        // opening containers
        PlayerInteractEvent e = interact();
        e.setCancelled(true);

        listener.onInteract(e);

        assertFalse(e.isCancelled(), "A player must always be able to open their own death chest");
        verify(manager).giveExperience(mockPlayer, chest);
    }

    @Test
    void testTeamMateIsStillSubjectToIslandProtection() {
        UUID owner = UUID.randomUUID();
        chest.setOwnerUUID(owner);
        chest.setChestLoc(chestLocation);
        when(island.getMemberSet()).thenReturn(ImmutableSet.of(owner, uuid));
        when(island.isAllowed(any(User.class), eq(accessFlag))).thenReturn(true);
        PlayerInteractEvent e = interact();
        e.setCancelled(true);

        listener.onInteract(e);

        assertTrue(e.isCancelled());
        verify(manager, never()).giveExperience(any(), any());
    }

    @Test
    void testKillerIsStillSubjectToIslandProtection() {
        settings.setKillerCanLoot(true);
        chest.setOwnerUUID(UUID.randomUUID());
        chest.setKillerUUID(uuid);
        chest.setChestLoc(chestLocation);
        PlayerInteractEvent e = interact();
        e.setCancelled(true);

        listener.onInteract(e);

        assertTrue(e.isCancelled());
        verify(manager, never()).giveExperience(any(), any());
    }

    @Test
    void testLeftClickIsIgnored() {
        PlayerInteractEvent e = new PlayerInteractEvent(mockPlayer, Action.LEFT_CLICK_BLOCK, null, chestBlock,
                BlockFace.UP);

        listener.onInteract(e);

        verify(manager, never()).giveExperience(any(), any());
    }

    @Test
    void testBlocksThatAreNotDeathChestsAreIgnored() {
        when(manager.getChestAt(any(Location.class))).thenReturn(Optional.empty());
        PlayerInteractEvent e = interact();

        listener.onInteract(e);

        assertFalse(e.isCancelled());
        verify(manager, never()).giveExperience(any(), any());
    }

    @Test
    void testOwnerMayBreakTheChest() {
        BlockBreakEvent e = new BlockBreakEvent(chestBlock, mockPlayer);

        listener.onBreak(e);

        assertFalse(e.isCancelled());
        verify(manager).claim(mockPlayer, chest);
        verify(manager).delete(chest);
    }

    @Test
    void testStrangerMayNotBreakTheChest() {
        chest.setOwnerUUID(UUID.randomUUID());
        when(island.getMemberSet()).thenReturn(ImmutableSet.of());
        BlockBreakEvent e = new BlockBreakEvent(chestBlock, mockPlayer);

        listener.onBreak(e);

        assertTrue(e.isCancelled());
        verify(manager, never()).delete(any());
    }

    @Test
    void testCloseRefillsTheChest() {
        Inventory inventory = mock(Inventory.class);
        when(inventory.getLocation()).thenReturn(chestLocation);
        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(inventory);
        when(view.getPlayer()).thenReturn(mockPlayer);
        InventoryCloseEvent e = new InventoryCloseEvent(view);

        listener.onClose(e);

        verify(manager).refill(chest);
    }

    @Test
    void testCloseOfAnInventoryWithNoLocationDoesNothing() {
        Inventory inventory = mock(Inventory.class);
        when(inventory.getLocation()).thenReturn(null);
        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(inventory);
        when(view.getPlayer()).thenReturn(mockPlayer);

        listener.onClose(new InventoryCloseEvent(view));

        verify(manager, never()).refill(any());
    }

    @Test
    void testExplosionSkipsDeathChests() {
        List<Block> blocks = new ArrayList<>(List.of(chestBlock));
        Entity entity = mock(Entity.class);

        listener.onEntityExplode(getExplodeEvent(entity, chestLocation, blocks));

        assertTrue(blocks.isEmpty(), "The death chest must be taken out of the explosion");
    }

    @Test
    void testExplosionProtectionCanBeTurnedOff() {
        settings.setProtectFromExplosions(false);
        List<Block> blocks = new ArrayList<>(List.of(chestBlock));
        Entity entity = mock(Entity.class);

        listener.onEntityExplode(getExplodeEvent(entity, chestLocation, blocks));

        assertEquals(1, blocks.size());
    }

    private InventoryMoveItemEvent moveFrom(Location sourceLocation) {
        Inventory source = mock(Inventory.class);
        when(source.getLocation()).thenReturn(sourceLocation);
        InventoryMoveItemEvent event = mock(InventoryMoveItemEvent.class);
        when(event.getSource()).thenReturn(source);
        return event;
    }

    @Test
    void testHopperCannotPullFromDeathChest() {
        when(manager.hasPlacedChests()).thenReturn(true);
        InventoryMoveItemEvent event = moveFrom(chestLocation);

        listener.onInventoryMove(event);

        verify(event).setCancelled(true);
    }

    @Test
    void testHopperCanPullFromOtherChests() {
        when(manager.hasPlacedChests()).thenReturn(true);
        when(manager.getChestAt(any(Location.class))).thenReturn(Optional.empty());
        InventoryMoveItemEvent event = moveFrom(chestLocation);

        listener.onInventoryMove(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void testHopperProtectionCanBeTurnedOff() {
        settings.setProtectFromHoppers(false);
        when(manager.hasPlacedChests()).thenReturn(true);
        InventoryMoveItemEvent event = moveFrom(chestLocation);

        listener.onInventoryMove(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void testHopperCheckSkippedWhenNoChestsArePlaced() {
        when(manager.hasPlacedChests()).thenReturn(false);
        InventoryMoveItemEvent event = moveFrom(chestLocation);

        listener.onInventoryMove(event);

        verify(event, never()).getSource();
        verify(event, never()).setCancelled(true);
    }

    /**
     * A double chest made of an ordinary chest at x=4 and a death chest at x=5. Its inventory
     * location is the midpoint, which floors to the ordinary half.
     */
    private Inventory doubleChestWithDeathChestOnTheRight() {
        Location ordinaryLocation = new Location(gameWorld, 4, 70, 5);
        org.bukkit.block.Chest left = mock(org.bukkit.block.Chest.class);
        when(left.getLocation()).thenReturn(ordinaryLocation);
        org.bukkit.block.Chest right = mock(org.bukkit.block.Chest.class);
        when(right.getLocation()).thenReturn(chestLocation);
        DoubleChest doubleChest = mock(DoubleChest.class);
        when(doubleChest.getLeftSide(false)).thenReturn(left);
        when(doubleChest.getRightSide(false)).thenReturn(right);
        Inventory inventory = mock(Inventory.class);
        when(inventory.getHolder(false)).thenReturn(doubleChest);
        when(inventory.getLocation()).thenReturn(new Location(gameWorld, 4.5, 70, 5));
        when(manager.getChestAt(any(Location.class))).thenReturn(Optional.empty());
        when(manager.getChestAt(chestLocation)).thenReturn(Optional.of(chest));
        return inventory;
    }

    @Test
    void testHopperCannotPullFromEitherHalfOfADoubleChest() {
        when(manager.hasPlacedChests()).thenReturn(true);
        Inventory source = doubleChestWithDeathChestOnTheRight();
        InventoryMoveItemEvent event = mock(InventoryMoveItemEvent.class);
        when(event.getSource()).thenReturn(source);

        listener.onInventoryMove(event);

        verify(event).setCancelled(true);
    }

    @Test
    void testHopperCanPullFromOrdinaryDoubleChest() {
        when(manager.hasPlacedChests()).thenReturn(true);
        Inventory source = doubleChestWithDeathChestOnTheRight();
        when(manager.getChestAt(chestLocation)).thenReturn(Optional.empty());
        InventoryMoveItemEvent event = mock(InventoryMoveItemEvent.class);
        when(event.getSource()).thenReturn(source);

        listener.onInventoryMove(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void testCloseOfADoubleChestRefillsTheDeathChestHalf() {
        Inventory inventory = doubleChestWithDeathChestOnTheRight();
        InventoryView view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(inventory);
        when(view.getPlayer()).thenReturn(mockPlayer);

        listener.onClose(new InventoryCloseEvent(view));

        verify(manager).refill(chest);
    }

    /**
     * A chest placed just west of the death chest, which joined up with it.
     */
    private BlockPlaceEvent placeBesideDeathChest(Chest placedData, Chest deathChestData) {
        when(manager.hasPlacedChests()).thenReturn(true);
        when(manager.getChestAt(any(Location.class))).thenReturn(Optional.empty());
        when(manager.getChestAt(chestLocation)).thenReturn(Optional.of(chest));
        when(chestBlock.getBlockData()).thenReturn(deathChestData);

        Block placed = mock(Block.class);
        when(placed.getBlockData()).thenReturn(placedData);
        Block other = mock(Block.class);
        when(other.getLocation()).thenReturn(new Location(gameWorld, 0, 70, 0));
        when(placed.getRelative(any(BlockFace.class))).thenReturn(other);
        when(placed.getRelative(BlockFace.EAST)).thenReturn(chestBlock);

        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(sch).runTask(any(), any(Runnable.class));
        return new BlockPlaceEvent(placed, null, other, new ItemStack(Material.CHEST), mockPlayer, true,
                org.bukkit.inventory.EquipmentSlot.HAND);
    }

    @Test
    void testChestPlacedBesideADeathChestIsKeptSingle() {
        Chest placedData = mock(Chest.class);
        when(placedData.getType()).thenReturn(Chest.Type.LEFT);
        Chest deathChestData = mock(Chest.class);
        when(deathChestData.getType()).thenReturn(Chest.Type.RIGHT);
        BlockPlaceEvent e = placeBesideDeathChest(placedData, deathChestData);

        listener.onPlace(e);

        verify(placedData).setType(Chest.Type.SINGLE);
        verify(e.getBlockPlaced()).setBlockData(placedData, false);
        verify(deathChestData).setType(Chest.Type.SINGLE);
        verify(chestBlock).setBlockData(deathChestData, false);
    }

    @Test
    void testChestPlacedAwayFromDeathChestsIsLeftAlone() {
        Chest placedData = mock(Chest.class);
        Chest deathChestData = mock(Chest.class);
        BlockPlaceEvent e = placeBesideDeathChest(placedData, deathChestData);
        when(manager.getChestAt(chestLocation)).thenReturn(Optional.empty());

        listener.onPlace(e);

        verify(sch, never()).runTask(any(), any(Runnable.class));
        verify(e.getBlockPlaced(), never()).setBlockData(any(), anyBoolean());
    }

    @Test
    void testNonChestBlockPlacedBesideADeathChestIsIgnored() {
        BlockPlaceEvent e = placeBesideDeathChest(mock(Chest.class), mock(Chest.class));
        when(e.getBlockPlaced().getBlockData()).thenReturn(mock(org.bukkit.block.data.BlockData.class));

        listener.onPlace(e);

        verify(sch, never()).runTask(any(), any(Runnable.class));
    }

    @Test
    void testSingleChestsAreNotRewritten() {
        Chest placedData = mock(Chest.class);
        when(placedData.getType()).thenReturn(Chest.Type.SINGLE);
        Chest deathChestData = mock(Chest.class);
        when(deathChestData.getType()).thenReturn(Chest.Type.SINGLE);
        BlockPlaceEvent e = placeBesideDeathChest(placedData, deathChestData);

        listener.onPlace(e);

        verify(e.getBlockPlaced(), never()).setBlockData(any(), anyBoolean());
        verify(chestBlock, never()).setBlockData(any(), eq(false));
    }

    @Test
    void testChestWithNoOwnerIsOpenToAnyone() {
        chest.setOwner(null);
        assertTrue(listener.canAccess(mockPlayer, chest));
    }
}
