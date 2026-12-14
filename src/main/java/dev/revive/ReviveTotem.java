package dev.revive;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class ReviveTotem extends JavaPlugin implements Listener {

    private NamespacedKey totemKey;
    private NamespacedKey recipeKey;
    private File dataFile;

    /** Players that died and are waiting for a revive. */
    private final Set<UUID> dead = new HashSet<>();
    /** reviver -> target (totem used, waiting for the nether star ritual). */
    private final Map<UUID, UUID> pending = new HashMap<>();
    /** dropped nether star entity -> reviver. */
    private final Map<UUID, UUID> stars = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        totemKey = new NamespacedKey(this, "revive_totem");
        recipeKey = new NamespacedKey(this, "revive_totem_recipe");
        dataFile = new File(getDataFolder(), "dead.yml");
        loadDead();
        registerRecipe();
        Bukkit.getPluginManager().registerEvents(this, this);

        // Checks every 5 ticks whether a tracked nether star is floating in water
        Bukkit.getScheduler().runTaskTimer(this, this::checkStars, 5L, 5L);
    }

    @Override
    public void onDisable() {
        Bukkit.removeRecipe(recipeKey);
        saveDead();
    }

    // ------------------------------------------------------------------ item + recipe

    private ItemStack createTotem() {
        ItemStack item = new ItemStack(Material.TOTEM_OF_UNDYING);
        item.editMeta(m -> {
            m.displayName(Component.text("Totem of Revival", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            m.lore(List.of(
                    Component.text("Right-click to choose a dead player.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("Then drop this totem in water.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false)));
            m.setEnchantmentGlintOverride(true);
            m.getPersistentDataContainer().set(totemKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private boolean isTotem(ItemStack item) {
        return item != null && item.getType() == Material.TOTEM_OF_UNDYING && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(totemKey, PersistentDataType.BYTE);
    }

    private void registerRecipe() {
        try {
            ShapedRecipe r = new ShapedRecipe(recipeKey, createTotem());
            List<String> shape = getConfig().getStringList("recipe.shape");
            r.shape(shape.toArray(new String[0]));
            ConfigurationSection ing = getConfig().getConfigurationSection("recipe.ingredients");
            if (ing != null) {
                for (String k : ing.getKeys(false)) {
                    r.setIngredient(k.charAt(0), Material.valueOf(ing.getString(k, "AIR").toUpperCase()));
                }
            }
            Bukkit.removeRecipe(recipeKey);
            boolean ok = Bukkit.addRecipe(r);
            getLogger().info("Totem of Revival recipe registered: " + ok + " shape=" + shape);
            for (Player online : Bukkit.getOnlinePlayers()) online.discoverRecipe(recipeKey);
        } catch (Exception e) {
            getLogger().severe("Invalid recipe in config.yml: " + e);
            e.printStackTrace();
        }
    }

    // ------------------------------------------------------------------ dead players storage

    private void loadDead() {
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String s : y.getStringList("dead")) {
            try { dead.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) {}
        }
    }

    private void saveDead() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("dead", dead.stream().map(UUID::toString).toList());
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("Could not save dead.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ death / respawn / join

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        dead.add(e.getEntity().getUniqueId());
        saveDead();
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (dead.contains(p.getUniqueId())) {
            Bukkit.getScheduler().runTask(this, () -> p.setGameMode(GameMode.SPECTATOR));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        p.discoverRecipe(recipeKey);
        if (dead.contains(p.getUniqueId())) p.setGameMode(GameMode.SPECTATOR);
    }

    /** Stop the Totem of Revival from being eaten as a normal totem of undying. */
    @EventHandler
    public void onResurrect(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        EquipmentSlot hand = e.getHand();
        if (hand == null) return;
        ItemStack used = p.getInventory().getItem(hand);
        if (isTotem(used)) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ GUI

    public static class ReviveGui implements InventoryHolder {
        final Map<Integer, UUID> slots = new HashMap<>();
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getHand() != EquipmentSlot.HAND && e.getHand() != EquipmentSlot.OFF_HAND) return;
        Player p = e.getPlayer();
        ItemStack item = p.getInventory().getItem(e.getHand());
        if (!isTotem(item)) return;
        e.setCancelled(true);

        List<Player> candidates = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (dead.contains(o.getUniqueId())) candidates.add(o);
        }
        if (candidates.isEmpty()) {
            p.sendMessage(Component.text("There are no dead players online to revive.", NamedTextColor.RED));
            return;
        }

        ReviveGui gui = new ReviveGui();
        int size = Math.min(54, ((candidates.size() - 1) / 9 + 1) * 9);
        gui.inv = Bukkit.createInventory(gui, size, Component.text("Choose a player to revive"));
        int slot = 0;
        for (Player o : candidates) {
            if (slot >= 54) break;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, m -> {
                m.setOwningPlayer(o);
                m.displayName(Component.text(o.getName(), NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false));
                m.lore(List.of(Component.text("Click to revive", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
            });
            gui.inv.setItem(slot, head);
            gui.slots.put(slot, o.getUniqueId());
            slot++;
        }
        p.openInventory(gui.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof ReviveGui gui)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        UUID targetId = gui.slots.get(e.getSlot());
        if (targetId == null) return;
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !dead.contains(targetId)) {
            p.sendMessage(Component.text("That player is no longer available.", NamedTextColor.RED));
            p.closeInventory();
            return;
        }

        if (!isTotem(p.getInventory().getItemInMainHand()) && !isTotem(p.getInventory().getItemInOffHand())) {
            p.sendMessage(Component.text("You need to hold the Totem of Revival.", NamedTextColor.RED));
            p.closeInventory();
            return;
        }

        pending.put(p.getUniqueId(), targetId);
        p.closeInventory();
        p.sendMessage(Component.text("Ritual started for " + target.getName() + "!", NamedTextColor.GOLD));
        p.sendMessage(Component.text("Now DROP the Totem of Revival into WATER. " + target.getName()
                + " will rise there struck by lightning.", NamedTextColor.AQUA));
    }

    // ------------------------------------------------------------------ nether star ritual

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (!pending.containsKey(p.getUniqueId())) return;
        if (!isTotem(e.getItemDrop().getItemStack())) return;
        stars.put(e.getItemDrop().getUniqueId(), p.getUniqueId());
    }

    private void checkStars() {
        if (stars.isEmpty()) return;
        Iterator<Map.Entry<UUID, UUID>> it = stars.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, UUID> en = it.next();
            if (!(Bukkit.getEntity(en.getKey()) instanceof Item item) || !item.isValid()) {
                it.remove();
                continue;
            }
            if (!item.isInWater()) continue;

            UUID reviverId = en.getValue();
            UUID targetId = pending.get(reviverId);
            Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
            Player reviver = Bukkit.getPlayer(reviverId);

            if (target == null || !dead.contains(targetId)) {
                if (reviver != null) {
                    reviver.sendMessage(Component.text("The chosen player is offline, the ritual failed.",
                            NamedTextColor.RED));
                }
                pending.remove(reviverId);
                it.remove();
                continue;
            }

            Location loc = item.getLocation();
            ItemStack star = item.getItemStack();
            if (star.getAmount() <= 1) item.remove();
            else { star.setAmount(star.getAmount() - 1); item.setItemStack(star); }

            pending.remove(reviverId);
            it.remove();
            revive(target, loc);
            if (reviver != null) {
                reviver.sendMessage(Component.text(target.getName() + " has been revived!", NamedTextColor.GREEN));
            }
        }
    }

    private void revive(Player target, Location loc) {
        dead.remove(target.getUniqueId());
        saveDead();

        target.setGameMode(GameMode.SURVIVAL);
        target.teleport(loc);
        var maxHp = target.getAttribute(Attribute.MAX_HEALTH);
        target.setHealth(maxHp != null ? maxHp.getValue() : 20.0);
        target.setFoodLevel(20);
        target.setSaturation(10f);
        target.setFireTicks(0);
        target.setFallDistance(0f);

        if (getConfig().getBoolean("real-lightning", false)) {
            loc.getWorld().strikeLightning(loc);
        } else {
            loc.getWorld().strikeLightningEffect(loc);
        }
        loc.getWorld().playSound(loc, Sound.ITEM_TOTEM_USE, 1f, 1f);
        target.showTitle(net.kyori.adventure.title.Title.title(
                Component.text("REVIVED", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text("Don't die again!", NamedTextColor.GRAY)));
        Bukkit.broadcast(Component.text(target.getName() + " was brought back from the dead!",
                NamedTextColor.GOLD));
    }

    // ------------------------------------------------------------------ command

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("give")) {
            Player target = args.length >= 2 ? Bukkit.getPlayer(args[1])
                    : (sender instanceof Player p ? p : null);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
                return true;
            }
            target.getInventory().addItem(createTotem());
            sender.sendMessage(Component.text("Gave a Totem of Revival to " + target.getName(),
                    NamedTextColor.GREEN));
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("recipe")) {
            sender.sendMessage(Component.text("Recipe shape: " + getConfig().getStringList("recipe.shape"), NamedTextColor.GOLD));
            ConfigurationSection ing = getConfig().getConfigurationSection("recipe.ingredients");
            if (ing != null) for (String k : ing.getKeys(false))
                sender.sendMessage(Component.text(k + " = " + ing.getString(k), NamedTextColor.YELLOW));
            return true;
        }
        sender.sendMessage(Component.text("Usage: /revivetotem <give [player] | recipe>", NamedTextColor.RED));
        return true;
    }
}
