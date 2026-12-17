package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

// сюжет сервера
final class Story implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final NamespacedKey key;
    private final File file;
    private final YamlConfiguration data;
    private boolean building;

    private static final String[] NAMES = {"Осколок голоса", "Осколок памяти", "Осколок имени", "Осколок тишины"};

    Story(SurvivalPlus plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "story");
        file = new File(plugin.getDataFolder(), "story.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить story.yml: " + e.getMessage());
        }
    }

    private World world() {
        return plugin.getServer().getWorlds().get(0);
    }

    private Location spot(int i) {
        return data.getLocation("spot" + i);
    }

    private String coords(int i) {
        Location l = spot(i);
        return "X " + l.getBlockX() + ", Z " + l.getBlockZ();
    }

    // ---------- постройки ----------

    private void find(int i, int tries) {
        if (i == 5) {
            for (int n = 0; n < 5; n++) build(n);
            data.set("started", true);
            save();
            building = false;
            for (Player p : plugin.getServer().getOnlinePlayers()) intro(p);
            plugin.getLogger().info("Сюжет запущен.");
            return;
        }
        if (tries > 60) {
            building = false;
            plugin.getLogger().warning("Не нашлось сухого места, повторите /mlore start");
            return;
        }
        Location spawn = world().getSpawnLocation();
        int zone = plugin.getConfig().getInt("zone-radius", 0);
        int max = zone > 0 ? Math.max(120, (int) (zone * 0.7)) : 900;
        double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        double radius = ThreadLocalRandom.current().nextDouble(max / 3.0, max);
        int x = spawn.getBlockX() + (int) (Math.cos(angle) * radius);
        int z = spawn.getBlockZ() + (int) (Math.sin(angle) * radius);
        world().getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Block ground = world().getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (!ground.getType().isSolid() || !world().getWorldBorder().isInside(ground.getLocation())) {
                find(i, tries + 1);
            } else {
                data.set("spot" + i, ground.getLocation());
                find(i + 1, 0);
            }
        });
    }

    private void set(Location o, int x, int y, int z, Material m) {
        o.clone().add(x, y, z).getBlock().setType(m, false);
    }

    private void base(Location o, int r, Material floor) {
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                set(o, x, 0, z, floor);
                set(o, x, -1, z, Material.COBBLESTONE);
                for (int y = 1; y <= 5; y++) set(o, x, y, z, Material.AIR);
            }
    }

    private void build(int n) {
        Location o = spot(n);
        switch (n) {
            case 0 -> { // радиовышка
                base(o, 3, Material.COBBLESTONE);
                for (int y = 1; y <= 12; y++) set(o, 0, y, 0, Material.IRON_BARS);
                set(o, 0, 13, 0, Material.LIGHTNING_ROD);
                set(o, 2, 1, 2, Material.COBWEB);
                set(o, -2, 1, -2, Material.SOUL_LANTERN);
            }
            case 1 -> { // брошенный дом
                base(o, 3, Material.SPRUCE_PLANKS);
                for (int a = -3; a <= 3; a++)
                    for (int y = 1; y <= 3; y++) {
                        if (ThreadLocalRandom.current().nextInt(6) != 0) set(o, a, y, -3, Material.SPRUCE_LOG);
                        set(o, -3, y, a, Material.SPRUCE_PLANKS);
                        set(o, 3, y, a, Material.SPRUCE_PLANKS);
                    }
                set(o, 2, 1, -2, Material.COBWEB);
                set(o, -2, 1, 2, Material.CAULDRON);
            }
            case 2 -> { // могилы
                base(o, 4, Material.PODZOL);
                for (int x = -3; x <= 3; x += 2) {
                    set(o, x, 1, -2, Material.MOSSY_COBBLESTONE_WALL);
                    set(o, x, 1, 2, Material.MOSSY_COBBLESTONE_WALL);
                }
                set(o, 0, 1, -3, Material.SOUL_LANTERN);
            }
            case 3 -> { // круг камней
                base(o, 4, Material.MOSS_BLOCK);
                int[][] ring = {{4, 0}, {-4, 0}, {0, 4}, {0, -4}, {3, 3}, {-3, 3}, {3, -3}, {-3, -3}};
                for (int[] p : ring)
                    for (int y = 1; y <= 3; y++) set(o, p[0], y, p[1], Material.DEEPSLATE_BRICKS);
            }
            default -> { // алтарь
                base(o, 4, Material.POLISHED_BLACKSTONE);
                set(o, 0, 1, 0, Material.LODESTONE);
                for (int x = -3; x <= 3; x += 6)
                    for (int z = -3; z <= 3; z += 6) {
                        set(o, x, 1, z, Material.POLISHED_BLACKSTONE_BRICK_WALL);
                        set(o, x, 2, z, Material.SOUL_LANTERN);
                    }
            }
        }
        if (n < 4) {
            set(o, 1, 1, 0, Material.BARREL);
            Container barrel = (Container) o.clone().add(1, 1, 0).getBlock().getState();
            barrel.getInventory().addItem(fragment(n), note(n));
        }
    }

    // ---------- предметы и записки ----------

    private ItemStack custom(Material material, String model, String name, int id) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.setItemModel(new NamespacedKey("survivalplus", model));
            m.itemName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, id);
        });
        return stack;
    }

    private ItemStack fragment(int n) {
        return custom(Material.PRISMARINE_SHARD, "shard" + (n + 1), NAMES[n], n + 1);
    }

    private ItemStack book(String title, String... pages) {
        ItemStack stack = new ItemStack(Material.WRITTEN_BOOK);
        stack.editMeta(BookMeta.class, m -> {
            m.setTitle(title);
            m.setAuthor("???");
            for (String page : pages) m.addPages(Component.text(page));
        });
        return stack;
    }

    private ItemStack note(int n) {
        String next = "\n\nДальше: " + coords(n + 1);
        return switch (n) {
            case 0 -> book("Журнал связиста",
                    "Вышку я поставил, чтобы нас услышали с большой земли. Ответили на пятнадцатой волне. Голос был мой.",
                    "Он повторял то, что я скажу только завтра. Я забираю жену и ухожу домой." + next);
            case 1 -> book("Дневник хозяйки",
                    "Муж вернулся с вышки дважды. Сначала один, потом второй. Оба знали, как зовут нашу кошку.",
                    "Второго я впустила. Первый до сих пор стучит. Или это второй? Ухожу к могилам." + next);
            case 2 -> book("Записи смотрителя",
                    "Здесь шесть камней и ни одного тела. Имена стираются по одному за ночь.",
                    "Кто забыт, того не видно. Но он всё ещё рядом и хочет, чтобы его позвали." + next);
            default -> book("Последняя страница",
                    "Голос, память, имя и тишина. Собери все четыре и коснись камня на алтаре.",
                    "Не для того, чтобы прогнать его. Чтобы вернуть." + next);
        };
    }

    private void give(Player p, ItemStack stack) {
        p.getInventory().addItem(stack).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
    }

    private void intro(Player p) {
        give(p, book("Мокрое письмо",
                "Если ты это читаешь, значит, остров снова принял гостей. Не верь тому, что ходит без тени.",
                "Начни с вышки: " + coords(0) + "\n\nКоординаты покажет компас."));
        Set<String> got = new HashSet<>(data.getStringList("got"));
        got.add(p.getUniqueId().toString());
        data.set("got", java.util.List.copyOf(got));
        save();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (data.getBoolean("started") && !data.getStringList("got").contains(e.getPlayer().getUniqueId().toString())) {
            intro(e.getPlayer());
        }
    }

    // ---------- финал ----------

    private int idOf(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return 0;
        return s.getItemMeta().getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (idOf(e.getItemInHand()) != 0) e.setCancelled(true);
    }

    @EventHandler
    public void onAltar(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null) return;
        if (b.getType() != Material.LODESTONE || !data.getBoolean("started")) return;
        if (!b.getLocation().equals(spot(4).clone().add(0, 1, 0))) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        ItemStack[] found = new ItemStack[4];
        for (ItemStack s : p.getInventory().getContents()) {
            int id = idOf(s);
            if (id >= 1 && id <= 4) found[id - 1] = s;
        }
        for (ItemStack s : found) {
            if (s == null) {
                p.sendActionBar(Component.text("Камень молчит. Чего-то не хватает.", NamedTextColor.GRAY));
                return;
            }
        }
        for (ItemStack s : found) s.setAmount(s.getAmount() - 1);
        finale(p);
    }

    private void finale(Player hero) {
        String[] lines = {"Голос вернулся.", "Память вернулась.", "Имя вернулось.", "Теперь тихо."};
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    p.showTitle(Title.title(Component.empty(), Component.text(line, NamedTextColor.AQUA)));
                    p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 1f, 0.6f);
                }
                world().strikeLightningEffect(spot(4));
            }, i * 60L);
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            give(hero, custom(Material.HEART_OF_THE_SEA, "heart", "Сердце острова", 9));
            plugin.getServer().broadcast(Component.text(
                    "«Спасибо. Меня звали Мирон. Я посторожу ваш остров».", NamedTextColor.GRAY));
        }, 260L);
    }

    // сердце в левой руке даёт ночное зрение (по клику правой рукой в воздух)
    @EventHandler
    public void onHeart(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR || idOf(e.getItem()) != 9) return;
        e.getPlayer().addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 6000, 0));
    }

    // ---------- команды ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0] : "";
        boolean started = data.getBoolean("started");
        if (sub.equals("start")) {
            if (started || building) {
                sender.sendMessage("Сюжет уже запущен");
                return true;
            }
            building = true;
            sender.sendMessage("Строю мир сюжета...");
            find(0, 0);
        } else if (sub.equals("status")) {
            sender.sendMessage(started ? "Сюжет идёт" : "Сюжет не запущен");
        } else if (sub.equals("reset")) {
            data.set("started", false);
            data.set("got", null);
            save();
            sender.sendMessage("Сюжет сброшен. Старые постройки остались в мире.");
        } else if (sub.equals("letter") && args.length > 1 && started) {
            Player p = plugin.getServer().getPlayerExact(args[1]);
            if (p != null) intro(p);
        } else if (sub.equals("tp") && args.length > 2 && started) {
            Player p = plugin.getServer().getPlayerExact(args[2]);
            int n = args[1].matches("[1-5]") ? Integer.parseInt(args[1]) - 1 : -1;
            if (p != null && n >= 0) p.teleportAsync(spot(n).clone().add(0.5, 1, 2.5));
        } else {
            return false;
        }
        return true;
    }
}
