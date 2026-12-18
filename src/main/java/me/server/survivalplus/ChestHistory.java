package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.Base64;

final class ChestHistory implements Listener, CommandExecutor {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final class Filter {
        String action = "all", player = "all", item = "all";
    }
    private static final class FilterMenu implements InventoryHolder {
        Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }
    private static final class HistoryMenu implements InventoryHolder {
        final String location;
        final int page;
        final List<String> rows;
        Inventory inventory;
        HistoryMenu(String location, int page, List<String> rows) {
            this.location = location; this.page = page; this.rows = rows;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final SurvivalPlus plugin;
    private final NamespacedKey itemKey;
    private final File file;
    private final Map<UUID, Filter> filters = new HashMap<>();

    ChestHistory(SurvivalPlus plugin) {
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "chest_inspector");
        file = new File(plugin.getDataFolder(), "chest-history.yml");
        registerRecipe();
    }

    private void registerRecipe() {
        ShapedRecipe recipe = new ShapedRecipe(new NamespacedKey(plugin, "chest_inspector"), inspector());
        recipe.shape("IRI", "RSR", "ICI");
        recipe.setIngredient('I', Material.IRON_INGOT);
        recipe.setIngredient('R', Material.REDSTONE);
        recipe.setIngredient('S', Material.SPYGLASS);
        recipe.setIngredient('C', Material.CHEST);
        plugin.getServer().addRecipe(recipe);
    }

    ItemStack inspector() {
        ItemStack item = new ItemStack(Material.PAPER);
        item.editMeta(meta -> {
            meta.itemName(Component.text("Анализатор сундуков", NamedTextColor.AQUA));
            meta.lore(List.of(Component.text("ПКМ по сундуку — история", NamedTextColor.WHITE),
                    Component.text("Shift + ПКМ — фильтры", NamedTextColor.WHITE)));
            meta.setItemModel(new NamespacedKey("survivalplus", "chest_inspector"));
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private boolean isInspector(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() == null || e.getAction() != Action.RIGHT_CLICK_BLOCK || !isInspector(e.getItem())) return;
        Block block = e.getClickedBlock();
        if (block == null || !(block.getState() instanceof org.bukkit.block.Container)) return;
        e.setCancelled(true);
        if (e.getPlayer().isSneaking()) openFilters(e.getPlayer());
        else show(e.getPlayer(), block);
    }

    private String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    private Map<String, Integer> contents(Inventory inv) {
        Map<String, Integer> result = new HashMap<>();
        for (ItemStack stack : inv.getContents()) {
            if (stack == null || stack.getType().isAir()) continue;
            String display = stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()
                    ? stack.getItemMeta().displayName().toString() : "";
            String k = stack.getType().name() + "\t" + display;
            result.merge(k, stack.getAmount(), Integer::sum);
        }
        return result;
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        if (top.getLocation() == null) return;
        Map<String, Integer> before = contents(top);
        String loc = key(top.getLocation().getBlock());
        plugin.getServer().getScheduler().runTask(plugin, () -> recordDiff(loc, p, before, contents(top)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        if (top.getLocation() == null) return;
        Map<String, Integer> before = contents(top);
        String loc = key(top.getLocation().getBlock());
        plugin.getServer().getScheduler().runTask(plugin, () -> recordDiff(loc, p, before, contents(top)));
    }

    private void recordDiff(String location, Player player, Map<String, Integer> before, Map<String, Integer> after) {
        Set<String> keys = new HashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String k : keys) {
            int delta = after.getOrDefault(k, 0) - before.getOrDefault(k, 0);
            if (delta == 0) continue;
            String[] parts = k.split("\t", 2);
            append(location, player, delta > 0 ? "ADD" : "REMOVE", parts[0], Math.abs(delta), parts.length > 1 ? parts[1] : "");
        }
    }

    private synchronized void append(String location, Player player, String action, String material, int amount, String display) {
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            org.bukkit.configuration.file.YamlConfiguration yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
            List<String> rows = yaml.getStringList("containers." + location);
            String encoded = Base64.getEncoder().encodeToString(display.getBytes(StandardCharsets.UTF_8));
            rows.add(System.currentTimeMillis() + "\t" + player.getUniqueId() + "\t" + player.getName()
                    + "\t" + action + "\t" + material + "\t" + amount + "\t" + encoded);
            if (rows.size() > 500) rows = new ArrayList<>(rows.subList(rows.size() - 500, rows.size()));
            yaml.set("containers." + location, rows);
            yaml.save(file);
        } catch (Exception ex) {
            plugin.getLogger().warning("Не удалось сохранить историю сундука: " + ex.getMessage());
        }
    }

    private Filter filter(Player p) {
        return filters.computeIfAbsent(p.getUniqueId(), id -> new Filter());
    }

    private void show(Player p, Block block) {
        org.bukkit.configuration.file.YamlConfiguration yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        List<String> source = yaml.getStringList("containers." + key(block));
        Filter f = filter(p);
        List<String> rows = new ArrayList<>();
        ListIterator<String> it = source.listIterator(source.size());
        while (it.hasPrevious()) {
            String row = it.previous();
            String[] a = row.split("\\t", -1);
            if (a.length < 7) continue;
            if (!f.action.equals("all") && !f.action.equalsIgnoreCase(a[3])) continue;
            if (!f.player.equals("all") && !f.player.equalsIgnoreCase(a[2])) continue;
            if (!f.item.equals("all") && !f.item.equalsIgnoreCase(a[4])) continue;
            rows.add(row);
        }
        openHistory(p, key(block), rows, 0);
    }

    private void openHistory(Player p, String location, List<String> rows, int page) {
        HistoryMenu holder = new HistoryMenu(location, page, rows);
        holder.inventory = plugin.getServer().createInventory(holder, 27,
                Component.text().append(Component.text("\uF001\uE004\uF002", NamedTextColor.WHITE)
                        .font(Key.key("survivalplus", "chest_history")))
                        .append(Component.text("ИСТОРИЯ СУНДУКА  " + (page + 1), NamedTextColor.WHITE)).build());
        int start = page * 21;
        for (int slot = 0; slot < 21 && start + slot < rows.size(); slot++) {
            String[] a = rows.get(start + slot).split("\\t", -1);
            if (a.length < 7) continue;
            Material material = Material.matchMaterial(a[4]);
            if (material == null || material.isAir()) material = Material.PAPER;
            ItemStack item = new ItemStack(material, Math.max(1, Math.min(64, Integer.parseInt(a[5]))));
            String action = a[3].equalsIgnoreCase("ADD") ? "Положил" : "Забрал";
            String timestamp;
            try { timestamp = DATE.format(Instant.ofEpochMilli(Long.parseLong(a[0]))); }
            catch (Exception ignored) { timestamp = "Неизвестно"; }
            item.editMeta(meta -> {
                meta.itemName(Component.text(a[4].toLowerCase(Locale.ROOT).replace('_', ' '), NamedTextColor.WHITE));
                meta.lore(List.of(
                        Component.text("Игрок: " + a[2], NamedTextColor.WHITE),
                        Component.text("Действие: " + action, NamedTextColor.WHITE),
                        Component.text("Количество: " + a[5], NamedTextColor.WHITE),
                        Component.text("Время: " + timestamp, NamedTextColor.WHITE)));
            });
            holder.inventory.setItem(slot, item);
        }
        holder.inventory.setItem(21, button(Material.ARROW, "Назад", "Предыдущая страница"));
        holder.inventory.setItem(22, button(Material.HOPPER, "Фильтры", "Настроить историю"));
        holder.inventory.setItem(23, button(Material.ARROW, "Вперёд", "Следующая страница"));
        holder.inventory.setItem(26, button(Material.BARRIER, "Закрыть", "Закрыть историю"));
        p.openInventory(holder.inventory);
    }

    @EventHandler public void onHistoryClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof HistoryMenu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        if (slot == 21 && menu.page > 0) openHistory(p, menu.location, menu.rows, menu.page - 1);
        else if (slot == 22) openFilters(p);
        else if (slot == 23 && (menu.page + 1) * 21 < menu.rows.size()) openHistory(p, menu.location, menu.rows, menu.page + 1);
        else if (slot == 26) p.closeInventory();
    }

    @EventHandler public void onHistoryDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof HistoryMenu) e.setCancelled(true);
    }

    private void openFilters(Player p) {
        Filter f = filter(p);
        FilterMenu holder = new FilterMenu();
        holder.inventory = plugin.getServer().createInventory(holder, 27,
                Component.text().append(Component.text("\uF001\uE003\uF002", NamedTextColor.WHITE)
                        .font(Key.key("survivalplus", "chest_filters")))
                        .append(Component.text("ФИЛЬТРЫ ИСТОРИИ СУНДУКА", NamedTextColor.WHITE)).build());
        holder.inventory.setItem(10, button(Material.HOPPER, "Действие: " + f.action, "Нажми: all → add → remove"));
        holder.inventory.setItem(13, button(Material.PLAYER_HEAD, "Игрок: " + f.player, "Настрой через /chestlog player <ник|all>"));
        holder.inventory.setItem(16, button(Material.CHEST, "Предмет: " + f.item, "Настрой через /chestlog item <материал|all>"));
        holder.inventory.setItem(22, button(Material.BARRIER, "Сбросить фильтры", "Очистить все фильтры"));
        p.openInventory(holder.inventory);
    }

    private ItemStack button(Material material, String name, String lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(m -> {
            m.itemName(Component.text(name, NamedTextColor.WHITE));
            m.lore(List.of(Component.text(lore, NamedTextColor.WHITE)));
        });
        return item;
    }

    @EventHandler public void onMenuClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof FilterMenu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        Filter f = filter(p);
        if (e.getSlot() == 10) f.action = f.action.equals("all") ? "add" : f.action.equals("add") ? "remove" : "all";
        else if (e.getSlot() == 22) filters.put(p.getUniqueId(), new Filter());
        else if (e.getSlot() != 13 && e.getSlot() != 16) return;
        openFilters(p);
    }

    @EventHandler public void onMenuDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof FilterMenu) e.setCancelled(true);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Команда доступна игроку.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            p.sendMessage(Component.text("/chestlog give — получить анализатор", NamedTextColor.WHITE));
            p.sendMessage(Component.text("/chestlog action <all|add|remove>", NamedTextColor.WHITE));
            p.sendMessage(Component.text("/chestlog player <ник|all>", NamedTextColor.WHITE));
            p.sendMessage(Component.text("/chestlog item <материал|all>", NamedTextColor.WHITE));
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> {
                p.getInventory().addItem(inspector());
                p.sendMessage(Component.text("Анализатор сундуков выдан.", NamedTextColor.GREEN));
            }
            case "action" -> {
                if (args.length < 2 || !Set.of("all", "add", "remove").contains(args[1].toLowerCase(Locale.ROOT))) return false;
                filter(p).action = args[1].equalsIgnoreCase("add") ? "ADD" :
                        args[1].equalsIgnoreCase("remove") ? "REMOVE" : "all";
                p.sendMessage(Component.text("Фильтр действия обновлён.", NamedTextColor.GREEN));
            }
            case "player" -> {
                if (args.length < 2) return false;
                filter(p).player = args[1];
                p.sendMessage(Component.text("Фильтр игрока обновлён.", NamedTextColor.GREEN));
            }
            case "item" -> {
                if (args.length < 2) return false;
                String item = args[1].toUpperCase(Locale.ROOT);
                if (!item.equals("ALL") && Material.matchMaterial(item) == null) {
                    p.sendMessage(Component.text("Неизвестный материал.", NamedTextColor.RED));
                    return true;
                }
                filter(p).item = item;
                p.sendMessage(Component.text("Фильтр предмета обновлён.", NamedTextColor.GREEN));
            }
            case "clear" -> {
                filters.put(p.getUniqueId(), new Filter());
                p.sendMessage(Component.text("Фильтры сброшены.", NamedTextColor.GREEN));
            }
            default -> { return false; }
        }
        return true;
    }
}
