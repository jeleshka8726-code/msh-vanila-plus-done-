package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// фанатские механики по мотивам MineShield IV
final class Lore implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final NamespacedKey brushKey;
    private final Map<Location, String> touched = new HashMap<>(); // сбрасывается при рестарте

    Lore(SurvivalPlus plugin) {
        this.plugin = plugin;
        brushKey = new NamespacedKey(plugin, "brush");

        ShapelessRecipe brush = new ShapelessRecipe(brushKey, item(Material.BRUSH, brushKey, "Светящаяся кисть"));
        brush.addIngredient(Material.BRUSH);
        brush.addIngredient(Material.GLOWSTONE_DUST);
        plugin.getServer().addRecipe(brush);

        radios = new Radio(plugin);
        plugin.getServer().getPluginManager().registerEvents(radios, plugin);
        plugin.getCommand("rname").setExecutor(radios);
        plugin.getCommand("mborder").setExecutor(this);

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::zone, 40L, 40L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::glow, 20L, 4L);
    }

    private final Radio radios;

    private ItemStack item(Material material, NamespacedKey key, String name) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta((ItemMeta m) -> {
            m.itemName(Component.text(name, NamedTextColor.AQUA));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 1);
            if (key.equals(brushKey)) {
                m.setItemModel(new NamespacedKey("survivalplus", "brush"));
                m.setEnchantmentGlintOverride(true);
            }
        });
        return stack;
    }

    private boolean is(ItemStack s, NamespacedKey key) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(key);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        Block block = e.getClickedBlock();

        if (is(held, brushKey) && e.getAction() == Action.RIGHT_CLICK_BLOCK && block != null) {
            String who = touched.get(block.getLocation());
            p.sendMessage(Component.text(who == null ? "Следов нет..." : "Отпечатки: " + who, NamedTextColor.YELLOW));
        } else if (block != null && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            touched.put(block.getLocation(), p.getName());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equals("mborder")) return radios.say(sender, args);
        if (args.length == 0) {
            sender.sendMessage("Граница: " + plugin.getConfig().getInt("zone-radius", 0) + " (0 = выключена)");
            return true;
        }
        int radius;
        try {
            radius = args[0].equals("off") ? 0 : Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            return false;
        }
        if (radius != 0 && radius < 100) {
            sender.sendMessage("Минимальный радиус 100");
            return true;
        }
        plugin.getConfig().set("zone-radius", radius);
        plugin.saveConfig();
        sender.sendMessage(radius == 0 ? "Граница выключена" : "Граница: " + radius + " блоков от спавна");
        return true;
    }

    void broadcast(int wave, String text) {
        radios.broadcast(wave, text);
    }

    // где сейчас горит свет от кисти (виден клиентам, мир не меняется)
    private final Map<UUID, Location> lights = new HashMap<>();

    private void glow() {
        Set<UUID> online = new HashSet<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            online.add(p.getUniqueId());
            upgrade(p, EquipmentSlot.HAND);
            upgrade(p, EquipmentSlot.OFF_HAND);
            boolean holds = is(p.getInventory().getItemInMainHand(), brushKey)
                    || is(p.getInventory().getItemInOffHand(), brushKey);
            Block eye = p.getEyeLocation().getBlock();
            Location next = holds && eye.getType().isAir() ? eye.getLocation() : null;
            Location old = lights.get(p.getUniqueId());
            if (old != null && !old.equals(next)) restore(old);
            if (next == null) {
                lights.remove(p.getUniqueId());
                continue;
            }
            lights.put(p.getUniqueId(), next);
            Levelled light = (Levelled) Material.LIGHT.createBlockData();
            light.setLevel(11);
            for (Player viewer : next.getWorld().getPlayers()) viewer.sendBlockChange(next, light);
        }
        lights.entrySet().removeIf(entry -> {
            if (online.contains(entry.getKey())) return false;
            restore(entry.getValue());
            return true;
        });
    }

    private void restore(Location l) {
        for (Player viewer : l.getWorld().getPlayers()) viewer.sendBlockChange(l, l.getBlock().getBlockData());
    }

    // старые кисти и радио получают новый вид и название без перекрафта
    private void upgrade(Player p, EquipmentSlot slot) {
        ItemStack old = p.getInventory().getItem(slot);
        ItemStack fresh = radios.upgraded(old);
        if (fresh == null) {
            if (!is(old, brushKey) || !old.getItemMeta().hasDisplayName()) return;
            fresh = item(Material.BRUSH, brushKey, "Светящаяся кисть");
            fresh.setAmount(old.getAmount());
        }
        p.getInventory().setItem(slot, fresh);
    }

    // Зона: за радиусом от спавна темнота и урон
    private void zone() {
        int radius = plugin.getConfig().getInt("zone-radius", 0);
        if (radius <= 0) return;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            World w = p.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL || p.getGameMode() != GameMode.SURVIVAL) continue;
            Location spawn = w.getSpawnLocation();
            if (Math.hypot(p.getX() - spawn.getX(), p.getZ() - spawn.getZ()) <= radius) continue;
            p.sendActionBar(Component.text("Вы в Зоне. Возвращайтесь!", NamedTextColor.DARK_RED));
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0));
            p.damage(3);
        }
    }

    ItemStack brush() {
        return item(Material.BRUSH, brushKey, "Светящаяся кисть");
    }

    Radio radios() {
        return radios;
    }

    ItemStack radio() {
        return radios.create(1, 1);
    }
}
