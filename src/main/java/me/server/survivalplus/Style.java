package me.server.survivalplus;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.List;

// название в списке серверов, оформление таба и меню
final class Style implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;

    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    Style(SurvivalPlus plugin) {
        this.plugin = plugin;
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Component header = text("tab-header");
            Component footer = text("tab-footer");
            for (Player p : plugin.getServer().getOnlinePlayers()) p.sendPlayerListHeaderAndFooter(header, footer);
        }, 20L, 40L);
    }

    // заголовок окна с фоном из ресурспака (шрифт survivalplus:<font>)
    static Component title(String font, String text) {
        return Component.text()
                .append(Component.text("\uF001\uE000\uF002", NamedTextColor.WHITE).font(Key.key("survivalplus", font)))
                .append(Component.text(text, NamedTextColor.WHITE)).build();
    }

    // кнопка с собственным значком (модель survivalplus:icon_<model>)
    static ItemStack button(String model, String name, String... lore) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(m -> {
            m.setItemModel(new NamespacedKey("survivalplus", "icon_" + model));
            m.itemName(Component.text(name, NamedTextColor.YELLOW));
            m.lore(java.util.Arrays.stream(lore).map(line -> (Component) Component.text(line, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)).toList());
        });
        return stack;
    }

    private Component text(String key) {
        return MiniMessage.miniMessage().deserialize(plugin.getConfig().getString(key, ""));
    }

    @EventHandler
    public void onPing(ServerListPingEvent e) {
        e.motd(text("motd"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        Menu menu = new Menu();
        menu.inventory = plugin.getServer().createInventory(menu, 27,
                // фон из ресурспака: сдвиг, картинка, сдвиг назад, заголовок
                Component.text()
                        .append(Component.text("\uF001\uE000\uF002", NamedTextColor.WHITE)
                                .font(Key.key("survivalplus", "menu")))
                        .append(text("menu-title").colorIfAbsent(NamedTextColor.WHITE))
                        .build());
        menu.inventory.setItem(10, icon(Material.DIAMOND, "daily", "<aqua>Ежедневная награда"));
        menu.inventory.setItem(12, icon(Material.OAK_STAIRS, "sit", "<gold>Сесть"));
        menu.inventory.setItem(14, icon(Material.ENDER_PEARL, "rtp", "<light_purple>Случайный телепорт"));
        menu.inventory.setItem(16, icon(Material.BOOK, "craft", "<green>Крафты",
                "<gray>Кисть, радио и антенна"));
        p.openInventory(menu.inventory);
        return true;
    }

    private ItemStack icon(Material material, String model, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.setItemModel(new NamespacedKey("survivalplus", "icon_" + model));
            m.itemName(MiniMessage.miniMessage().deserialize(name));
            m.lore(List.of(lore).stream().map(line -> MiniMessage.miniMessage().deserialize(line)
                    .decoration(TextDecoration.ITALIC, false)).toList());
        });
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        String command = switch (e.getSlot()) {
            case 10 -> "survivalplus:daily";
            case 12 -> "survivalplus:sit";
            case 14 -> "survivalplus:rtp";
            case 16 -> {
                plugin.getServer().getScheduler().runTask(plugin, () -> crafts(p, 0));
                yield null;
            }
            default -> null;
        };
        if (command == null) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            p.performCommand(command);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------- страницы крафтов ----------

    private static final String[] RECIPES = {"brush", "radio", "radio_iron", "radio_diamond", "antenna", "antenna_iron", "chest_inspector"};
    private static final String[] TITLES = {"Кисть", "Радио", "Железное радио", "Алмазное радио", "Антенна", "Железная антенна", "Анализатор сундуков"};
    private static final int[] GRID = {1, 2, 3, 10, 11, 12, 19, 20, 21};

    private static final class Crafts implements InventoryHolder {
        final int page;
        Inventory inventory;
        Crafts(int page) {
            this.page = page;
        }
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private ItemStack result(String recipe) {
        return plugin.getServer().getRecipe(new NamespacedKey(plugin, recipe)).getResult();
    }

    private void crafts(Player p, int page) {
        Crafts holder = new Crafts(page);
        holder.inventory = plugin.getServer().createInventory(holder, 45,
                Component.text()
                        .append(Component.text("\uF001\uE001\uF002", NamedTextColor.WHITE)
                                .font(Key.key("survivalplus", "crafts")))
                        .append(Component.text(TITLES[page] + "  " + (page + 1) + "/" + RECIPES.length, NamedTextColor.WHITE))
                        .build());
        ItemStack i = new ItemStack(Material.IRON_INGOT);
        ItemStack r = new ItemStack(Material.REDSTONE);
        ItemStack b = new ItemStack(Material.IRON_BLOCK);
        ItemStack d = new ItemStack(Material.DIAMOND);
        ItemStack[] grid = switch (page) {
            case 0 -> new ItemStack[]{null, null, null, null, new ItemStack(Material.BRUSH),
                    new ItemStack(Material.GLOWSTONE_DUST), null, null, null};
            case 1 -> new ItemStack[]{i, new ItemStack(Material.COPPER_INGOT), r,
                    null, null, null, null, null, null};
            case 2 -> new ItemStack[]{i, r, i, b, result("radio"), b, i, r, i};
            case 3 -> new ItemStack[]{null, d, null, d, result("radio_iron"), d, null, d, null};
            case 4 -> new ItemStack[]{i, i, i, i, new ItemStack(Material.LIGHTNING_ROD), i, i, i, i};
            case 5 -> new ItemStack[]{b, d, b, i, result("antenna"), i, b, d, b};
            default -> new ItemStack[]{i, r, i, r, new ItemStack(Material.SPYGLASS), r,
                    i, new ItemStack(Material.CHEST), i};
        };
        for (int n = 0; n < grid.length; n++) holder.inventory.setItem(GRID[n], grid[n]);
        holder.inventory.setItem(15, result(RECIPES[page]));
        holder.inventory.setItem(36, nav("prev", "Назад"));
        holder.inventory.setItem(40, nav("exit", "Выйти в меню"));
        holder.inventory.setItem(44, nav("next", "Вперёд"));
        p.openInventory(holder.inventory);
    }

    private ItemStack nav(String model, String name) {
        ItemStack stack = icon(Material.ARROW, model, "<yellow>" + name);
        return stack;
    }

    @EventHandler
    public void onCraftsClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Crafts page)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (slot == 36) crafts(p, (page.page + RECIPES.length - 1) % RECIPES.length);
            if (slot == 44) crafts(p, (page.page + 1) % RECIPES.length);
            if (slot == 40) p.performCommand("survivalplus:menu");
        });
    }

    @EventHandler
    public void onCraftsDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Crafts) e.setCancelled(true);
    }
}
