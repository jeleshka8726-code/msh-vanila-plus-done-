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

final class Compass implements Listener {
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

    private final SurvivalPlus plugin;
    private final NamespacedKey modeKey, deathKey, targetKey, selectedKey;
    private final NamespacedKey[] marks = new NamespacedKey[3];
    private final Map<UUID, BossBar> bars = new HashMap<>();

    Compass(SurvivalPlus plugin) {
        this.plugin = plugin;
        modeKey = new NamespacedKey(plugin, "compass_mode");
        deathKey = new NamespacedKey(plugin, "compass_death");
        targetKey = new NamespacedKey(plugin, "compass_target");
        selectedKey = new NamespacedKey(plugin, "compass_selected_mark");
        for (int i = 0; i < 3; i++) marks[i] = new NamespacedKey(plugin, "compass_mark_" + (i + 1));
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    private int get(Player p, NamespacedKey key) {
        return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }
    private String getString(Player p, NamespacedKey key) {
        return p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }
    private boolean holds(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.COMPASS
                || p.getInventory().getItemInOffHand().getType() == Material.COMPASS;
    }

    // Часть цифр намеренно зашифрована, если компаса нет в руке.
    private Component number(int value, boolean clear) {
        String text = Integer.toString(value);
        if (clear) return Component.text(text, NamedTextColor.WHITE);
        int digits = text.startsWith("-") ? text.length() - 1 : text.length();
        int hidden = Math.min(2, digits);
        return Component.text(text.substring(0, text.length() - hidden), NamedTextColor.WHITE)
                .append(Component.text("0".repeat(hidden), NamedTextColor.DARK_GRAY, TextDecoration.OBFUSCATED));
    }

    private String targetName(int target) {
        if (target >= 1 && target <= 3) return "Метка " + target;
        return target == 4 ? "Место смерти" : "выключена";
    }

    private Component line(Player p, boolean clear) {
        Location l = p.getLocation();
        Component text = Component.text("X ", NamedTextColor.GOLD).append(number(l.getBlockX(), clear))
                .append(Component.text("  Y ", NamedTextColor.GOLD)).append(number(l.getBlockY(), clear))
                .append(Component.text("  Z ", NamedTextColor.GOLD)).append(number(l.getBlockZ(), clear));
        int target = get(p, targetKey);
        if (target == 0) return text;
        String saved = target == 4 ? getString(p, deathKey) :
                (target >= 1 && target <= 3 ? getString(p, marks[target - 1]) : null);
        if (saved == null) return text;
        String[] s = saved.split(",", -1);
        if (s.length < 3 || !s[0].equals(p.getWorld().getName())) return text;
        try {
            double dx = Integer.parseInt(s[1]) - l.getX();
            double dz = Integer.parseInt(s[2]) - l.getZ();
            double angle = Math.toDegrees(Math.atan2(-dx, dz)) - l.getYaw();
            String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
            String arrow = arrows[Math.floorMod((int) Math.round(angle / 45), 8)];
            return text.append(Component.text("   " + targetName(target) + " " + arrow + " "
                    + (int) Math.hypot(dx, dz) + " м", NamedTextColor.AQUA));
        } catch (NumberFormatException ignored) {
            return text;
        }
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

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        BossBar bar = bars.remove(e.getPlayer().getUniqueId());
        if (bar != null) e.getPlayer().hideBossBar(bar);
    }

    private String place(Location l) {
        return l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockZ();
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        e.getEntity().getPersistentDataContainer().set(deathKey, PersistentDataType.STRING, place(e.getEntity().getLocation()));
    }

    @EventHandler public void onOpen(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getAction() != Action.RIGHT_CLICK_AIR || !p.isSneaking() || e.getItem() == null
                || e.getItem().getType() != Material.COMPASS) return;
        e.setCancelled(true);
        Menu menu = new Menu();
        menu.inventory = plugin.getServer().createInventory(menu, 27, Component.text()
                .append(Component.text("\uF001\uE000\uF002", NamedTextColor.WHITE).font(Key.key("survivalplus", "menu")))
                .append(Component.text("Компас", NamedTextColor.WHITE)).build());
        draw(p, menu.inventory);
        p.openInventory(menu.inventory);
    }

    private void draw(Player p, Inventory inv) {
        String[] modes = {"выключены", "над хотбаром", "на боссбаре"};
        int mode = Math.floorMod(get(p, modeKey), 3);
        int selected = Math.max(1, Math.min(3, get(p, selectedKey)));
        int target = get(p, targetKey);
        inv.clear();
        inv.setItem(10, button(Material.ITEM_FRAME, "Координаты: " + modes[mode], "Нажми, чтобы переключить режим"));
        inv.setItem(11, button(Material.RED_BANNER, (selected == 1 ? "▶ " : "") + "Выбрать метку 1",
                getString(p, marks[0]) == null ? "Пустая" : "Сохранена"));
        inv.setItem(13, button(Material.ORANGE_BANNER, (selected == 2 ? "▶ " : "") + "Выбрать метку 2",
                getString(p, marks[1]) == null ? "Пустая" : "Сохранена"));
        inv.setItem(15, button(Material.YELLOW_BANNER, (selected == 3 ? "▶ " : "") + "Выбрать метку 3",
                getString(p, marks[2]) == null ? "Пустая" : "Сохранена"));
        inv.setItem(12, button(Material.LODESTONE, "Сохранить метку " + selected, "Запомнить текущие координаты"));
        inv.setItem(16, button(Material.ARROW, "Цель: " + targetName(target), "Переключить стрелку между метками и смертью"));
        inv.setItem(18, button(Material.BARRIER, "Удалить метку " + selected, "Удаляет только выбранную метку"));
        inv.setItem(22, button(Material.GRAY_DYE, "Снять закрепление", "Отключить стрелку, метки останутся"));
        inv.setItem(26, button(Material.OAK_DOOR, "Закрыть"));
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

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        var data = p.getPersistentDataContainer();
        switch (e.getSlot()) {
            case 10 -> data.set(modeKey, PersistentDataType.INTEGER, (get(p, modeKey) + 1) % 3);
            case 11, 13, 15 -> data.set(selectedKey, PersistentDataType.INTEGER,
                    e.getSlot() == 11 ? 1 : e.getSlot() == 13 ? 2 : 3);
            case 12 -> {
                int selected = Math.max(1, Math.min(3, get(p, selectedKey)));
                data.set(marks[selected - 1], PersistentDataType.STRING, place(p.getLocation()));
                data.set(targetKey, PersistentDataType.INTEGER, selected);
                p.sendMessage(Component.text("Метка " + selected + " сохранена.", NamedTextColor.GREEN));
            }
            case 16 -> {
                int next = (get(p, targetKey) + 1) % 5;
                data.set(targetKey, PersistentDataType.INTEGER, next);
            }
            case 18 -> {
                int selected = Math.max(1, Math.min(3, get(p, selectedKey)));
                data.remove(marks[selected - 1]);
                if (get(p, targetKey) == selected) data.set(targetKey, PersistentDataType.INTEGER, 0);
                p.sendMessage(Component.text("Метка " + selected + " удалена.", NamedTextColor.YELLOW));
            }
            case 22 -> data.set(targetKey, PersistentDataType.INTEGER, 0);
            case 26 -> {
                plugin.getServer().getScheduler().runTask(plugin, () -> { p.closeInventory(); });
                return;
            }
            default -> { return; }
        }
        draw(p, e.getInventory());
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
