package world.bentobox.deathchest.commands;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.eclipse.jdt.annotation.NonNull;

import world.bentobox.bentobox.api.localization.TextVariables;
import world.bentobox.bentobox.api.panels.PanelItem;
import world.bentobox.bentobox.api.panels.builders.PagedPanelBuilder;
import world.bentobox.bentobox.api.panels.builders.PanelItemBuilder;
import world.bentobox.bentobox.api.user.User;
import world.bentobox.deathchest.DeathChest;
import world.bentobox.deathchest.data.DeathChestRecord;
import world.bentobox.deathchest.util.WorldName;

/**
 * The panel opened by {@code /<gamemode> deathchest}: one icon per chest, left click to claim
 * held items, right click to teleport.
 *
 * @author preston16161
 */
public class DeathChestPanel {

    private static final String REF = "deathchest.panel.";

    private final DeathChestCommand command;
    private final DeathChest addon;
    private final User user;
    private final List<DeathChestRecord> chests;

    /**
     * @param command the command, for claiming and teleporting
     * @param addon   addon
     * @param user    player the panel is for
     * @param chests  their chests, newest first
     */
    public DeathChestPanel(DeathChestCommand command, DeathChest addon, User user, List<DeathChestRecord> chests) {
        this.command = command;
        this.addon = addon;
        this.user = user;
        this.chests = chests;
    }

    /**
     * Open the panel.
     */
    public void open() {
        builder().build();
    }

    PagedPanelBuilder builder() {
        // One row per 9 chests plus the row for the page buttons, then more pages
        int rows = Math.clamp((chests.size() + 8) / 9 + 1L, PagedPanelBuilder.MIN_ROWS, PagedPanelBuilder.MAX_ROWS);
        PagedPanelBuilder builder = new PagedPanelBuilder().user(user).name(user.getTranslation(REF + "title"))
                .rows(rows);
        boolean canTeleport = command.canTeleport(user);
        for (int i = 0; i < chests.size(); i++) {
            builder.item(icon(i + 1, chests.get(i), canTeleport));
        }
        return builder;
    }

    private PanelItem icon(int number, @NonNull DeathChestRecord chest, boolean canTeleport) {
        Location loc = chest.getChestLoc();
        int held = addon.getManager().readItems(chest).size();
        List<String> lore = new ArrayList<>();
        lore.add(user.getTranslation(REF + "where", TextVariables.DESCRIPTION, loc == null
                ? user.getTranslation("deathchest.commands.player.held-by-addon")
                : WorldName.describe(addon, user, loc)));
        lore.add(user.getTranslation(REF + "time", "[time]", command.timeLeft(user, chest)));
        if (held > 0) {
            lore.add(user.getTranslation(REF + "held", TextVariables.NUMBER, String.valueOf(held)));
        }
        if (held > 0 || chest.getExperience() > 0) {
            lore.add(user.getTranslation(REF + "click-claim"));
        }
        if (loc != null && canTeleport) {
            lore.add(user.getTranslation(REF + "click-teleport"));
        }
        String id = chest.getUniqueId();
        return new PanelItemBuilder().icon(iconMaterial(chest))
                .name(user.getTranslation(REF + "chest", TextVariables.NUMBER, String.valueOf(number)))
                .description(lore)
                .clickHandler((panel, clicker, click, slot) -> onClick(clicker, click, id))
                .build();
    }

    private Material iconMaterial(@NonNull DeathChestRecord chest) {
        if (chest.isVirtual()) {
            return Material.ENDER_CHEST;
        }
        Material material = addon.getManager().getChestMaterial();
        return material != null && material.isItem() ? material : Material.CHEST;
    }

    /**
     * Find the chest again by its id, as it may have expired or been emptied since the panel
     * opened, then claim or teleport.
     */
    private boolean onClick(User clicker, ClickType click, String id) {
        clicker.closeInventory();
        Optional<DeathChestRecord> chest = addon.getManager().getChests(clicker.getUniqueId()).stream()
                .filter(c -> c.getUniqueId().equals(id)).findFirst();
        if (chest.isEmpty()) {
            clicker.sendMessage(REF + "gone");
        } else if (click.isRightClick()) {
            command.teleport(clicker, chest.get());
        } else if (click.isLeftClick()) {
            command.claim(clicker, chest.get());
        }
        return true;
    }
}
