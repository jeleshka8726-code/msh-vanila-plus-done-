package me.server.survivalplus;

import net.kyori.adventure.inventory.Book;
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

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;
import java.util.Set;

// название в списке серверов, оформление таба и меню
final class Style implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;

    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        List<String> commands; // для окна команд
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

    // обычный предмет Minecraft в качестве кнопки
    static ItemStack plain(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.itemName(Component.text(name, NamedTextColor.YELLOW));
            m.lore(java.util.Arrays.stream(lore).map(line -> (Component) Component.text(line, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)).toList());
        });
        return stack;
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
        menu.inventory.setItem(11, plain(Material.CRAFTING_TABLE, "Рецепты", "Кисть, радио, антенны и другое"));
        menu.inventory.setItem(13, plain(Material.COMMAND_BLOCK, "Команды", "Что можно писать на сервере"));
        menu.inventory.setItem(15, plain(Material.WRITTEN_BOOK, "Инфо", "Список обновлений по датам"));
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
        Menu menu = (Menu) e.getInventory().getHolder();
        int slot = e.getSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (menu.commands == null) {
                if (slot == 11) crafts(p, 0);
                else if (slot == 13) openCommands(p);
                else if (slot == 15) {
                    p.closeInventory();
                    info(p);
                }
            } else if (slot == 22) {
                p.performCommand("survivalplus:menu");
            } else if (slot >= 10 && slot - 10 < menu.commands.size()) {
                String name = menu.commands.get(slot - 10);
                if (RUNNABLE.contains(name)) {
                    p.closeInventory();
                    p.performCommand("survivalplus:" + name);
                }
            }
        });
    }

    // ---------- команды и инфо ----------

    private static final Set<String> RUNNABLE = Set.of("daily", "sit", "rtp");

    private Material commandIcon(String name) {
        return switch (name) {
            case "daily" -> Material.DIAMOND;
            case "sit" -> Material.OAK_STAIRS;
            case "rtp" -> Material.ENDER_PEARL;
            case "r" -> Material.NOTE_BLOCK;
            case "rname" -> Material.NAME_TAG;
            case "chestlog" -> Material.CHEST;
            default -> Material.PAPER;
        };
    }

    // список берётся из plugin.yml: команды с правами (для админов) не показываются
    private void openCommands(Player p) {
        Menu menu = new Menu();
        menu.commands = new java.util.ArrayList<>();
        menu.inventory = plugin.getServer().createInventory(menu, 27, title("menu", "Команды"));
        var all = plugin.getDescription().getCommands();
        for (String name : new java.util.TreeSet<>(all.keySet())) {
            var data = all.get(name);
            if (data.containsKey("permission") || name.equals("menu") || menu.commands.size() >= 7) continue;
            menu.commands.add(name);
            String description = String.valueOf(data.getOrDefault("description", ""));
            String usage = String.valueOf(data.getOrDefault("usage", "/" + name));
            boolean runs = RUNNABLE.contains(name);
            menu.inventory.setItem(9 + menu.commands.size(), runs
                    ? plain(commandIcon(name), "/" + name, description, usage, "Нажми, чтобы выполнить")
                    : plain(commandIcon(name), "/" + name, description, usage));
        }
        menu.inventory.setItem(22, plain(Material.ARROW, "Назад"));
        p.openInventory(menu.inventory);
    }

    // список обновлений: changelog.yml в папке плагина, одна страница на дату
    private void info(Player p) {
        File file = new File(plugin.getDataFolder(), "changelog.yml");
        if (!file.exists()) plugin.saveResource("changelog.yml", false);
        var entries = YamlConfiguration.loadConfiguration(file).getMapList("entries");
        List<Component> pages = new java.util.ArrayList<>();
        for (var entry : entries) {
            String date = String.valueOf(entry.get("date"));
            Object raw = entry.get("changes");
            List<?> changes = raw instanceof List<?> list ? list : List.of();
            Component page = Component.text(date + "\n", NamedTextColor.DARK_BLUE, TextDecoration.BOLD);
            int length = 0;
            for (Object change : changes) {
                String line = "• " + change + "\n";
                if (length + line.length() > 230) { // не помещается, продолжаем на новой странице
                    pages.add(page);
                    page = Component.text(date + " (продолжение)\n", NamedTextColor.DARK_BLUE, TextDecoration.BOLD);
                    length = 0;
                }
                page = page.append(Component.text(line, NamedTextColor.BLACK));
                length += line.length();
            }
            pages.add(page);
        }
        if (pages.isEmpty()) pages.add(Component.text("Пока записей нет"));
        p.openBook(Book.book(Component.text("Обновления"), Component.text("Сервер"), pages));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // ---------- страницы крафтов ----------

    private static final String[] RECIPES = {"brush", "radio", "radio_iron", "radio_diamond", "antenna", "antenna_iron", "chest_inspector", "thermometer"};
    private static final String[] TITLES = {"Кисть", "Радио", "Железное радио", "Алмазное радио", "Антенна", "Железная антенна", "Анализатор сундуков", "Термометр"};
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
            case 6 -> new ItemStack[]{i, r, i, r, new ItemStack(Material.SPYGLASS), r,
                    i, new ItemStack(Material.CHEST), i};
            default -> new ItemStack[]{null, new ItemStack(Material.GLASS_PANE), null,
                    null, r, null, null, i, null};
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
