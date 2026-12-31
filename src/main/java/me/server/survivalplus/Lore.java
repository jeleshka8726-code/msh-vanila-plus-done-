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
        plugin.getCommand("mgive").setExecutor(this);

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
        if (!command.getName().equals("mgive")) return radios.say(sender, args);
        if (args.length == 0) return false;
        Player target = args.length > 1 ? plugin.getServer().getPlayerExact(args[1])
                : sender instanceof Player p ? p : null;
        if (target == null) {
            sender.sendMessage("Укажите ник игрока, который сейчас на сервере");
            return true;
        }
        ItemStack stack = switch (args[0]) {
            case "brush" -> brush();
            case "radio" -> radio();
            case "radio2" -> radios.create(2, 1);
            case "radio3" -> radios.create(3, 1);
            case "antenna" -> radios.antenna();
            case "antenna2" -> radios.antenna(2);
            case "thermometer" -> Thermometer.create(plugin);
            default -> null;
        };
        if (stack == null) return false;
        final Player receiver = target;
        receiver.getInventory().addItem(stack).values()
                .forEach(rest -> receiver.getWorld().dropItem(receiver.getLocation(), rest));
        sender.sendMessage("Выдано: " + args[0] + " для " + receiver.getName());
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
