package me.server.survivalplus;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

// компас: закреплённые координаты (часть цифр зашифрована), метка и место смерти
final class Compass implements Listener {
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final SurvivalPlus plugin;
    private final NamespacedKey modeKey, markKey, deathKey, targetKey;
    private final Map<UUID, BossBar> bars = new HashMap<>();

    Compass(SurvivalPlus plugin) {
        this.plugin = plugin;
        modeKey = new NamespacedKey(plugin, "compass_mode");   // 0 выкл, 1 над хотбаром, 2 боссбар
        markKey = new NamespacedKey(plugin, "compass_mark");
        deathKey = new NamespacedKey(plugin, "compass_death");
        targetKey = new NamespacedKey(plugin, "compass_target"); // 0 нет, 1 метка, 2 смерть
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    private int get(Player p, NamespacedKey key) {
        return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }

    private boolean holds(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.COMPASS
                || p.getInventory().getItemInOffHand().getType() == Material.COMPASS;
    }

    // без компаса две последние цифры каждого числа скрыты
    private Component number(int value, boolean clear) {
        String text = Integer.toString(value);
        if (clear) return Component.text(text, NamedTextColor.WHITE);
        int digits = text.startsWith("-") ? text.length() - 1 : text.length();
        int hidden = Math.min(2, digits);
        return Component.text(text.substring(0, text.length() - hidden), NamedTextColor.WHITE)
                .append(Component.text("0".repeat(hidden), NamedTextColor.DARK_GRAY, TextDecoration.OBFUSCATED));
    }

    private Component line(Player p, boolean clear) {
        Location l = p.getLocation();
        Component text = Component.text("X ", NamedTextColor.GOLD).append(number(l.getBlockX(), clear))
                .append(Component.text("  Y ", NamedTextColor.GOLD)).append(number(l.getBlockY(), clear))
                .append(Component.text("  Z ", NamedTextColor.GOLD)).append(number(l.getBlockZ(), clear));
        int target = get(p, targetKey);
        if (!clear || target == 0) return text;
        String saved = p.getPersistentDataContainer().get(target == 1 ? markKey : deathKey, PersistentDataType.STRING);
        if (saved == null) return text;
        String[] s = saved.split(",");
        if (!s[0].equals(p.getWorld().getName())) return text;
        double dx = Integer.parseInt(s[1]) - l.getX();
        double dz = Integer.parseInt(s[2]) - l.getZ();
        // стрелка относительно взгляда игрока
        double angle = Math.toDegrees(Math.atan2(-dx, dz)) - l.getYaw();
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        String arrow = arrows[Math.floorMod((int) Math.round(angle / 45), 8)];
        return text.append(Component.text("   " + (target == 1 ? "Метка " : "Смерть ") + arrow + " "
                + (int) Math.hypot(dx, dz) + " м", NamedTextColor.AQUA));
    }

    private void tick() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            int mode = get(p, modeKey);
            boolean clear = holds(p);
            if (mode == 2) {
                BossBar bar = bars.computeIfAbsent(p.getUniqueId(),
                        id -> BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS));
                bar.name(line(p, clear));
                p.showBossBar(bar);
            } else {
                BossBar bar = bars.remove(p.getUniqueId());
                if (bar != null) p.hideBossBar(bar);
                if (mode == 1 || clear) p.sendActionBar(line(p, clear));
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        bars.remove(e.getPlayer().getUniqueId());
    }

    private String place(Location l) {
        return l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockZ();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getEntity().getPersistentDataContainer().set(deathKey, PersistentDataType.STRING, place(e.getEntity().getLocation()));
    }

    // Shift + ПКМ по воздуху с компасом
    @EventHandler
    public void onOpen(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getAction() != Action.RIGHT_CLICK_AIR || !p.isSneaking() || e.getItem() == null
                || e.getItem().getType() != Material.COMPASS) return;
        Menu menu = new Menu();
        menu.inventory = plugin.getServer().createInventory(menu, 27, Component.text()
                .append(Component.text("\uF001\uE000\uF002", NamedTextColor.WHITE).font(Key.key("survivalplus", "menu")))
                .append(Component.text("Компас", NamedTextColor.WHITE))
                .build());
        draw(p, menu.inventory);
        p.openInventory(menu.inventory);
    }

    private void draw(Player p, Inventory inventory) {
        String[] modes = {"не закреплены", "над хотбаром", "на боссбаре"};
        String[] targets = {"выключена", "к метке", "к месту смерти"};
        inventory.setItem(10, button(Material.ITEM_FRAME, "Координаты: " + modes[get(p, modeKey)],
                "Без компаса часть цифр зашифрована"));
        inventory.setItem(12, button(Material.RED_BANNER, "Поставить метку здесь", "Запомнит это место"));
        inventory.setItem(14, button(Material.ARROW, "Стрелка: " + targets[get(p, targetKey)],
                "Видна, пока компас в руке"));
        inventory.setItem(16, button(Material.BARRIER, "Закрыть"));
    }

    private ItemStack button(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.itemName(Component.text(name, NamedTextColor.YELLOW));
            m.lore(Arrays.stream(lore).map(s -> (Component) Component.text(s, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)).toList());
        });
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        var data = p.getPersistentDataContainer();
        switch (e.getSlot()) {
            case 10 -> data.set(modeKey, PersistentDataType.INTEGER, (get(p, modeKey) + 1) % 3);
            case 12 -> {
                data.set(markKey, PersistentDataType.STRING, place(p.getLocation()));
                data.set(targetKey, PersistentDataType.INTEGER, 1);
                p.sendMessage(Component.text("Метка сохранена", NamedTextColor.GREEN));
            }
            case 14 -> data.set(targetKey, PersistentDataType.INTEGER, (get(p, targetKey) + 1) % 3);
            case 16 -> {
                plugin.getServer().getScheduler().runTask(plugin, () -> p.closeInventory());
                return;
            }
            default -> {
                return;
            }
        }
        draw(p, e.getInventory());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
