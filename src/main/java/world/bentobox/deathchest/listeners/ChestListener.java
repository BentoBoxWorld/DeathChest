package world.bentobox.deathchest.listeners;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import world.bentobox.bentobox.api.localization.TextVariables;
import world.bentobox.bentobox.api.user.User;
import world.bentobox.deathchest.DeathChest;
import world.bentobox.deathchest.data.DeathChestManager;
import world.bentobox.deathchest.data.DeathChestRecord;

/**
 * Guards death chest blocks and keeps their records in step with what is in the world.
 *
 * @author tastybento
 */
public class ChestListener implements Listener {

    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH,
            BlockFace.WEST);

    private final DeathChest addon;

    public ChestListener(DeathChest addon) {
        this.addon = addon;
    }

    private DeathChestManager manager() {
        return addon.getManager();
    }

    /**
     * Stop the wrong player opening a death chest, and hand over its experience to the right one.
     * <p>
     * This runs late, and also sees clicks that are already cancelled, so that a player can
     * always open their own death chest. A chest left at a PvP kill site can be on someone
     * else's island, where island protection stops visitors opening containers. That is undone
     * for the chest's owner only. Anyone else this addon lets in, such as a team mate or the
     * killer, is still subject to the island's protection.
     *
     * @param e interact event
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) {
            return;
        }
        Optional<DeathChestRecord> found = manager().getChestAt(e.getClickedBlock().getLocation());
        if (found.isEmpty()) {
            return;
        }
        DeathChestRecord chest = found.get();
        boolean blocked = e.useInteractedBlock() == Event.Result.DENY;
        if (e.getPlayer().getUniqueId().equals(chest.getOwnerUUID())) {
            if (blocked) {
                e.setUseInteractedBlock(Event.Result.ALLOW);
            }
        } else if (!canAccess(e.getPlayer(), chest)) {
            if (!blocked) {
                e.setCancelled(true);
                User.getInstance(e.getPlayer()).sendMessage("deathchest.errors.not-your-chest", TextVariables.NAME,
                        String.valueOf(chest.getOwnerName()));
            }
            return;
        } else if (blocked) {
            return;
        }
        manager().giveExperience(e.getPlayer(), chest);
    }


    /**
     * When a death chest is closed, top it up from anything the addon is still holding, and
     * clear it away if it is empty.
     *
     * @param e close event
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        deathChestsIn(e.getInventory()).forEach(chest -> manager().refill(chest));
    }

    /**
     * Only someone who could open the chest may break it. Breaking it drops the contents, so
     * the record goes with it.
     *
     * @param e break event
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Optional<DeathChestRecord> found = manager().getChestAt(e.getBlock().getLocation());
        if (found.isEmpty()) {
            return;
        }
        DeathChestRecord chest = found.get();
        if (!canAccess(e.getPlayer(), chest)) {
            e.setCancelled(true);
            User.getInstance(e.getPlayer()).sendMessage("deathchest.errors.not-your-chest", TextVariables.NAME,
                    String.valueOf(chest.getOwnerName()));
            return;
        }
        // The block's own contents drop with it. Whatever the addon is still holding has to be
        // handed over explicitly or it would be lost with the record.
        manager().claim(e.getPlayer(), chest);
        manager().delete(chest);
    }

    /**
     * Keep death chests out of explosion block lists.
     *
     * @param e explosion event
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (addon.getSettings().isProtectFromExplosions()) {
            e.blockList().removeIf(b -> manager().getChestAt(b.getLocation()).isPresent());
        }
    }

    /**
     * Keep death chests out of block explosion lists, such as beds in the nether.
     *
     * @param e explosion event
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (addon.getSettings().isProtectFromExplosions()) {
            e.blockList().removeIf(b -> manager().getChestAt(b.getLocation()).isPresent());
        }
    }

    /**
     * Stop hoppers and hopper minecarts pulling items out of a death chest. Moving items into
     * a death chest is harmless, so only the source is checked.
     *
     * @param e inventory move event
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInventoryMove(InventoryMoveItemEvent e) {
        // This event fires very often, so skip the location lookup when it can't matter
        if (!addon.getSettings().isProtectFromHoppers() || !manager().hasPlacedChests()) {
            return;
        }
        if (deathChestsIn(e.getSource()).findAny().isPresent()) {
            e.setCancelled(true);
        }
    }

    /**
     * Stop a chest placed beside a death chest from joining it into a double chest. A double
     * chest shares one inventory, so a hopper under the ordinary half could empty the death
     * chest. The merge is undone a tick later, once the placement and its neighbour updates
     * have finished.
     *
     * @param e place event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block placed = e.getBlockPlaced();
        if (!manager().hasPlacedChests() || !(placed.getBlockData() instanceof Chest)) {
            return;
        }
        List<Block> deathChests = SIDES.stream().map(placed::getRelative)
                .filter(b -> manager().getChestAt(b.getLocation()).isPresent()).toList();
        if (!deathChests.isEmpty()) {
            Bukkit.getScheduler().runTask(addon.getPlugin(), () -> {
                makeSingle(placed);
                deathChests.forEach(ChestListener::makeSingle);
            });
        }
    }

    /**
     * Turn half of a double chest back into a single chest, without physics so it does not
     * connect again.
     *
     * @param block block to fix
     */
    private static void makeSingle(Block block) {
        BlockData data = block.getBlockData();
        if (data instanceof Chest chest && chest.getType() != Chest.Type.SINGLE) {
            chest.setType(Chest.Type.SINGLE);
            block.setBlockData(chest, false);
        }
    }

    /**
     * Find the death chests behind an inventory. A double chest has two halves, and its
     * inventory location is the midpoint between them, so each half is checked by its own
     * location.
     *
     * @param inventory inventory to check
     * @return the death chest records for this inventory, usually none and at most two
     */
    private Stream<DeathChestRecord> deathChestsIn(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder(false);
        if (holder instanceof DoubleChest doubleChest) {
            return Stream.of(doubleChest.getLeftSide(false), doubleChest.getRightSide(false))
                    .map(ChestListener::locationOf).flatMap(loc -> manager().getChestAt(loc).stream());
        }
        return manager().getChestAt(inventory.getLocation()).stream();
    }

    private static Location locationOf(InventoryHolder half) {
        return half instanceof org.bukkit.block.Chest chest ? chest.getLocation() : null;
    }

    /**
     * @param player player trying to get at a chest
     * @param chest  the chest record
     * @return true if this player may open or break the chest
     */
    boolean canAccess(Player player, DeathChestRecord chest) {
        UUID owner = chest.getOwnerUUID();
        if (owner == null || owner.equals(player.getUniqueId())) {
            return true;
        }
        if (addon.getSettings().isKillerCanLoot() && player.getUniqueId().equals(chest.getKillerUUID())) {
            return true;
        }
        // Anyone else needs the island's DEATH_CHEST_ACCESS rank where the chest sits, and the
        // chest's owner must still be in that island's team. Otherwise a player who died and was
        // then kicked, or left, would have their chest looted by the team they left.
        Location chestLocation = chest.getChestLoc();
        return chestLocation != null && addon.getIslands().getIslandAt(chestLocation)
                .map(island -> island.getMemberSet().contains(owner)
                        && island.isAllowed(User.getInstance(player), addon.getAccessFlag()))
                .orElse(false);
    }
}
