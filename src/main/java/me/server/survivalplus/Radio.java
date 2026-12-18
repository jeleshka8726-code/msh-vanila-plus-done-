package me.server.survivalplus;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

// радио трёх уровней и антенны
final class Radio implements Listener, CommandExecutor {
    private static final class Settings implements InventoryHolder {
        final Block block;
        Inventory inventory;
        Settings(Block block) {
            this.block = block;
        }
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final int MAX_DIAMOND_ANTENNAS = 5;
    private static final int MAX_NETHERITE_ANTENNAS = 5;
    private static final String[] NAMES = {"Радио", "Железное радио", "Алмазное радио", "Незеритовое радио"};
    // Координаты креплений относительно центра блока. Для алмазного радио первые пять
    // позиций оставлены прежними, чтобы не менять его существующий внешний вид.
    private static final double[][] DIAMOND_ANTENNA_SPOTS = {{-.35, -.35}, {.35, -.35}, {-.35, .35}, {.35, .35}, {0, 0}};
    // Пять разъёмов в один аккуратный ряд на верхней панели станции.
    private static final double[][] NETHERITE_ANTENNA_SPOTS = {
            {-.37, 0}, {-.185, 0}, {0, 0}, {.185, 0}, {.37, 0}
    };
    private static final String[] SPACE_SIGNALS = {
            "...приём... объект не отвечает на наши позывные...",
            "Источник сигнала находится за пределами известных карт. Это не координаты — это предупреждение.",
            "...мы оставили станцию включённой. Если вы слышите это, значит, она пережила нас.",
            "Последняя запись: НЕ СМОТРИТЕ НА НЕБО, КОГДА СИГНАЛ СТАНЕТ ЧИСТЫМ."
    };

    private final SurvivalPlus plugin;
    private final NamespacedKey radioKey, tierKey, antennaKey, ironAntennaKey, ironRecipe, diamondRecipe, netheriteRecipe;
    private final File file, extraFile;
    private final YamlConfiguration data, extra; // волна; уровень и антенны

    Radio(SurvivalPlus plugin) {
        this.plugin = plugin;
        radioKey = new NamespacedKey(plugin, "radio");
        tierKey = new NamespacedKey(plugin, "radio_tier");
        antennaKey = new NamespacedKey(plugin, "antenna");
        ironAntennaKey = new NamespacedKey(plugin, "iron_antenna");
        ironRecipe = new NamespacedKey(plugin, "radio_iron");
        diamondRecipe = new NamespacedKey(plugin, "radio_diamond");
        netheriteRecipe = new NamespacedKey(plugin, "radio_netherite");
        file = new File(plugin.getDataFolder(), "radios.yml");
        extraFile = new File(plugin.getDataFolder(), "radio-levels.yml");
        data = YamlConfiguration.loadConfiguration(file);
        extra = YamlConfiguration.loadConfiguration(extraFile);
        recipes();
    }

    private void recipes() {
        ShapelessRecipe basic = new ShapelessRecipe(radioKey, create(1, 1));
        basic.addIngredient(Material.IRON_INGOT);
        basic.addIngredient(Material.COPPER_INGOT);
        basic.addIngredient(Material.REDSTONE);
        plugin.getServer().addRecipe(basic);

        ShapedRecipe iron = new ShapedRecipe(ironRecipe, create(2, 1));
        iron.shape("IRI", "BXB", "IRI");
        iron.setIngredient('I', Material.IRON_INGOT);
        iron.setIngredient('R', Material.REDSTONE);
        iron.setIngredient('B', Material.IRON_BLOCK);
        iron.setIngredient('X', Material.NOTE_BLOCK);
        plugin.getServer().addRecipe(iron);

        ShapedRecipe diamond = new ShapedRecipe(diamondRecipe, create(3, 1));
        diamond.shape(" D ", "DXD", " D ");
        diamond.setIngredient('D', Material.DIAMOND);
        diamond.setIngredient('X', Material.NOTE_BLOCK);
        plugin.getServer().addRecipe(diamond);

        ShapedRecipe netherite = new ShapedRecipe(netheriteRecipe, create(4, 1));
        netherite.shape(" N ", "NXN", " N ");
        netherite.setIngredient('N', Material.NETHERITE_INGOT);
        netherite.setIngredient('X', Material.NOTE_BLOCK);
        plugin.getServer().addRecipe(netherite);

        // Обычная антенна — прежний рецепт для алмазного радио.
        ShapedRecipe antenna = new ShapedRecipe(antennaKey, antenna());
        antenna.shape("III", "ILI", "III");
        antenna.setIngredient('I', Material.IRON_INGOT);
        antenna.setIngredient('L', Material.LIGHTNING_ROD);
        plugin.getServer().addRecipe(antenna);

        // Железная антенна — отдельный, более дорогой рецепт для незеритовой станции.
        ShapedRecipe ironAntenna = new ShapedRecipe(ironAntennaKey, ironAntenna());
        ironAntenna.shape("III", "IBI", "ILI");
        ironAntenna.setIngredient('I', Material.IRON_INGOT);
        ironAntenna.setIngredient('B', Material.IRON_BLOCK);
        ironAntenna.setIngredient('L', Material.LIGHTNING_ROD);
        plugin.getServer().addRecipe(ironAntenna);
    }

    // ---------- предметы ----------

    private static int range(int tier, int antennas) {
        return switch (tier) {
            case 1 -> 150;
            case 2 -> 250;
            case 3 -> 500 + 100 * antennas;
            case 4 -> 2000 + 250 * antennas;
            default -> 150;
        };
    }

    ItemStack create(int tier, int wave) {
        ItemStack stack = new ItemStack(Material.NOTE_BLOCK);
        stack.editMeta(m -> {
            m.itemName(Component.text(NAMES[tier - 1], NamedTextColor.AQUA));
            m.lore(List.of(Component.text("Дальность: " + range(tier, 0) + " блоков", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, wave);
            m.getPersistentDataContainer().set(tierKey, PersistentDataType.INTEGER, tier);
            if (tier == 1) {
                var cmd = m.getCustomModelDataComponent();
                cmd.setStrings(List.of("radio"));
                m.setCustomModelDataComponent(cmd);
            } else {
                String model = switch (tier) {
                    case 2 -> "radio_iron";
                    case 3 -> "radio_diamond";
                    case 4 -> "radio_netherite";
                    default -> "radio";
                };
                m.setItemModel(new NamespacedKey("survivalplus", model));
            }
        });
        return stack;
    }

    ItemStack antenna() {
        ItemStack stack = new ItemStack(Material.LIGHTNING_ROD);
        stack.editMeta(m -> {
            m.itemName(Component.text("Обычная антенна", NamedTextColor.GOLD));
            m.lore(List.of(Component.text("+100 блоков к дальности", NamedTextColor.GRAY),
                    Component.text("Только для алмазного радио", NamedTextColor.GRAY))
                    .stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
            m.setItemModel(new NamespacedKey("survivalplus", "antenna"));
            m.getPersistentDataContainer().set(antennaKey, PersistentDataType.INTEGER, 1);
        });
        return stack;
    }

    ItemStack ironAntenna() {
        ItemStack stack = new ItemStack(Material.LIGHTNING_ROD);
        stack.editMeta(m -> {
            m.itemName(Component.text("Железная антенна", NamedTextColor.WHITE));
            m.lore(List.of(Component.text("+250 блоков к дальности", NamedTextColor.GRAY),
                    Component.text("Только для незеритового радио", NamedTextColor.GRAY))
                    .stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
            m.setItemModel(new NamespacedKey("survivalplus", "iron_antenna"));
            m.getPersistentDataContainer().set(ironAntennaKey, PersistentDataType.INTEGER, 1);
        });
        return stack;
    }

    private boolean isRadio(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(radioKey);
    }

    private boolean isAntenna(ItemStack s) {
        return s != null && s.hasItemMeta() && (s.getItemMeta().getPersistentDataContainer().has(antennaKey)
                || s.getItemMeta().getPersistentDataContainer().has(ironAntennaKey));
    }

    private boolean isIronAntenna(ItemStack s) {
        return s != null && s.hasItemMeta()
                && s.getItemMeta().getPersistentDataContainer().has(ironAntennaKey);
    }

    private int wave(ItemStack s) {
        return s.getItemMeta().getPersistentDataContainer().getOrDefault(radioKey, PersistentDataType.INTEGER, 1);
    }

    private int tier(ItemStack s) {
        return s.getItemMeta().getPersistentDataContainer().getOrDefault(tierKey, PersistentDataType.INTEGER, 1);
    }

    private int number(ItemStack s, String setting, int fallback) {
        return s.getItemMeta().getPersistentDataContainer()
                .getOrDefault(new NamespacedKey(plugin, setting), PersistentDataType.INTEGER, fallback);
    }

    private String station(ItemStack s) {
        return s.getItemMeta().getPersistentDataContainer()
                .getOrDefault(new NamespacedKey(plugin, "name"), PersistentDataType.STRING, "");
    }

    private ItemStack withSettings(ItemStack radio, int range, int keep, int sign, String name) {
        radio.editMeta(m -> {
            var pdc = m.getPersistentDataContainer();
            pdc.set(new NamespacedKey(plugin, "range"), PersistentDataType.INTEGER, range);
            pdc.set(new NamespacedKey(plugin, "keep"), PersistentDataType.INTEGER, keep);
            pdc.set(new NamespacedKey(plugin, "sign"), PersistentDataType.INTEGER, sign);
            pdc.set(new NamespacedKey(plugin, "name"), PersistentDataType.STRING, name);
        });
        return radio;
    }

    private static int effective(int custom, int max) {
        return custom <= 0 ? max : Math.min(custom, max);
    }

    private int heldRange(ItemStack s) {
        return effective(number(s, "range", 0), range(tier(s), 0));
    }

    private int placedRange(String id) {
        return effective(extra.getInt(id + ".range", 0), range(placedTier(id), antennas(id)));
    }

    private Component signed(int sign, String name, Player p, String text) {
        String who = sign == 1 ? p.getName() + ": " : sign == 2 && !name.isEmpty() ? "«" + name + "»: " : "";
        return Component.text(who + text);
    }

    // старые радио получают новое название
    ItemStack upgraded(ItemStack old) {
        if (!isRadio(old) || !old.getItemMeta().hasDisplayName()) return null;
        ItemStack fresh = create(tier(old), wave(old));
        fresh.setAmount(old.getAmount());
        return fresh;
    }

    // ---------- крафт ----------

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        if (!(e.getRecipe() instanceof Keyed recipe)) return;
        int need = recipe.getKey().equals(ironRecipe) ? 1
                : recipe.getKey().equals(diamondRecipe) ? 2
                : recipe.getKey().equals(netheriteRecipe) ? 3 : 0;
        if (need == 0) return;
        ItemStack center = e.getInventory().getMatrix()[4];
        e.getInventory().setResult(isRadio(center) && tier(center) == need
                ? withSettings(create(need + 1, wave(center)), number(center, "range", 0),
                        number(center, "keep", 1), number(center, "sign", 0), station(center))
                : null);
    }

    @EventHandler
    public void onCrafter(CrafterCraftEvent e) {
        NamespacedKey key = e.getRecipe().getKey();
        if (key.equals(ironRecipe) || key.equals(diamondRecipe) || key.equals(netheriteRecipe)) e.setCancelled(true);
    }

    // ---------- поставленные радио ----------

    private String id(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private static Location location(World world, String id) {
        String[] k = id.split(",");
        return new Location(world, Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
    }

    private boolean placed(Block b) {
        return data.contains(id(b));
    }

    private int placedTier(String id) {
        return extra.getInt(id + ".tier", 1);
    }

    private int antennas(String id) {
        return extra.getInt(id + ".ant", 0);
    }

    private void save() {
        try {
            data.save(file);
            extra.save(extraFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить радио: " + e.getMessage());
        }
    }

    private Block radioBlock(Entity entity) {
        String id = entity.getPersistentDataContainer().get(radioKey, PersistentDataType.STRING);
        return id == null ? null : location(entity.getWorld(), id).getBlock();
    }

    private void spawnModel(Location at, ItemStack stack, float scale, float yaw, String id) {
        at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(stack);
            var t = d.getTransformation();
            t.getScale().set(scale);
            t.getTranslation().set(0f, (scale - 1) / 2, 0f); // низ модели остаётся на земле
            d.setTransformation(t);
            d.setRotation(yaw, 0);
            d.getPersistentDataContainer().set(radioKey, PersistentDataType.STRING, id);
        });
    }

    private void skin(Block b, float yaw, int tier) {
        String id = id(b);
        float step = tier >= 3 ? 90f : 45f;
        float scale = tier == 4 ? 1.08f : 1f;
        spawnModel(b.getLocation().add(0.5, 0.5, 0.5), create(tier, 1), scale,
                Math.round(yaw / step) * step, id);
        b.getWorld().spawn(b.getLocation().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(tier == 4 ? 1.08f : tier == 1 ? 0.8f : tier == 2 ? 0.9f : 1.02f);
            i.setInteractionHeight(tier == 4 ? 1.25f : tier == 1 ? 0.6f : tier == 2 ? 0.65f : 0.9f);
            i.getPersistentDataContainer().set(radioKey, PersistentDataType.STRING, id);
        });
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (b.getType() == Material.NOTE_BLOCK) b.setType(Material.AIR);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlaceAntenna(BlockPlaceEvent e) {
        if (isAntenna(e.getItemInHand())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        ItemStack item = e.getItemInHand();
        if (!isRadio(item)) return;
        String id = id(e.getBlockPlaced());
        data.set(id, wave(item));
        extra.set(id + ".tier", tier(item));
        extra.set(id + ".ant", 0);
        extra.set(id + ".range", number(item, "range", 0));
        extra.set(id + ".keep", number(item, "keep", 1));
        extra.set(id + ".sign", number(item, "sign", 0));
        extra.set(id + ".name", station(item));
        extra.set(id + ".owner", e.getPlayer().getUniqueId().toString());
        save();
        skin(e.getBlockPlaced(), e.getPlayer().getYaw(), tier(item));
    }

    // ПКМ по поставленному: антенна или смена волны
    @EventHandler
    public void onUse(PlayerInteractEntityEvent e) {
        Block b = radioBlock(e.getRightClicked());
        if (b == null || e.getHand() != EquipmentSlot.HAND || !placed(b)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        String id = id(b);
        ItemStack held = p.getInventory().getItemInMainHand();
        if (isAntenna(held)) {
            int radioTier = placedTier(id);
            boolean iron = isIronAntenna(held);
            boolean correctRadio = iron ? radioTier == 4 : radioTier == 3;
            if (!correctRadio) {
                p.sendActionBar(Component.text(iron
                        ? "Железная антенна подходит только к незеритовому радио"
                        : "Обычная антенна подходит только к алмазному радио", NamedTextColor.RED));
                return;
            }
            int count = antennas(id);
            int limit = iron ? MAX_NETHERITE_ANTENNAS : MAX_DIAMOND_ANTENNAS;
            if (count >= limit) {
                p.sendActionBar(Component.text("Установлено максимальное число антенн: " + limit, NamedTextColor.RED));
            } else {
                double[][] spots = iron ? NETHERITE_ANTENNA_SPOTS : DIAMOND_ANTENNA_SPOTS;
                double top = iron ? (15.0 / 16.0 * 1.08 + (1.08 - 1.0) / 2.0) : 0.875;
                Location at = b.getLocation().add(0.5 + spots[count][0], top + 0.5,
                        0.5 + spots[count][1]);
                spawnModel(at, iron ? ironAntenna() : antenna(), iron ? 0.92f : 1f, 0f, id);
                extra.set(id + ".ant", count + 1);
                save();
                if (p.getGameMode() != GameMode.CREATIVE) held.setAmount(held.getAmount() - 1);
                p.sendActionBar(Component.text("Антенн: " + (count + 1) + "/" + limit
                        + " · дальность " + placedRange(id), NamedTextColor.GOLD));
            }
            return;
        }
        if (p.isSneaking()) {
            openSettings(p, b);
            return;
        }
        int next = data.getInt(id) % 20 + 1;
        data.set(id, next);
        save();
        p.sendActionBar(Component.text("Волна " + next + " · дальность " + placedRange(id), NamedTextColor.AQUA));
    }

    // удар по радио подбирает его вместе с антеннами
    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        Block b = radioBlock(e.getAttacked());
        if (b == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!placed(b) || !new BlockBreakEvent(b, p).callEvent()) return;
        remove(b, p.getGameMode() != GameMode.CREATIVE);
    }

    private void remove(Block b, boolean drop) {
        String id = id(b);
        List<ItemStack> drops = new ArrayList<>();
        int keep = extra.getInt(id + ".keep", 1);
        drops.add(withSettings(create(placedTier(id), keep == 1 ? data.getInt(id, 1) : 1),
                extra.getInt(id + ".range", 0), keep, extra.getInt(id + ".sign", 0),
                extra.getString(id + ".name", "")));
        for (int i = 0; i < antennas(id); i++) drops.add(placedTier(id) == 4 ? ironAntenna() : antenna());
        // Удаляем все сущности комплекта, включая высоко расположенные антенны.
        for (Entity near : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.5, 0.5), 2.5, 4.0, 2.5)) {
            if (b.equals(radioBlock(near))) near.remove();
        }
        data.set(id, null);
        extra.set(id, null);
        save();
        if (drop) drops.forEach(s -> b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.2, 0.5), s));
    }

    // радио из самой первой версии стояло нотным блоком
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOldRadioBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (b.getType() != Material.NOTE_BLOCK || !placed(b)) return;
        e.setDropItems(false);
        remove(b, e.getPlayer().getGameMode() != GameMode.CREATIVE);
    }

    // ПКМ по воздуху с радио в руке меняет волну
    @EventHandler
    public void onAir(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_AIR) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!isRadio(held)) return;
        int next = wave(held) % 20 + 1;
        held.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, next));
        p.sendActionBar(Component.text("Волна " + next + " · дальность " + heldRange(held), NamedTextColor.AQUA));
    }

    // ---------- связь ----------

    boolean say(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length == 0) return false;
        ItemStack held = p.getInventory().getItemInMainHand();
        String text = String.join(" ", args);
        if (isRadio(held)) {
            send(p.getLocation(), heldRange(held), wave(held),
                    signed(number(held, "sign", 0), station(held), p, text));
            return true;
        }
        String best = null;
        double bestDistance = 16; // не дальше 4 блоков
        for (String id : data.getKeys(false)) {
            if (!id.startsWith(p.getWorld().getName() + ",")) continue;
            double d = location(p.getWorld(), id).distanceSquared(p.getLocation());
            if (d <= bestDistance) {
                best = id;
                bestDistance = d;
            }
        }
        if (best == null) {
            p.sendMessage(Component.text("Возьмите радио в руку или подойдите к нему", NamedTextColor.RED));
        } else {
            send(location(p.getWorld(), best), placedRange(best), data.getInt(best),
                    signed(extra.getInt(best + ".sign", 0), extra.getString(best + ".name", ""), p, text));
        }
        return true;
    }

    private void send(Location from, int range, int wave, Component text) {
        for (Player p : from.getWorld().getPlayers()) {
            boolean hears = holds(p, wave) && p.getLocation().distanceSquared(from) <= (double) range * range;
            hears = hears || nearPlaced(p, wave, from, range);
            if (hears) deliver(p, wave, text);
        }
    }

    // сообщения сервера и Невидимки доходят без ограничения дальности
    void broadcast(int wave, String text) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (holds(p, wave) || nearPlaced(p, wave, null, 0)) deliver(p, wave, Component.text(text));
        }
    }

    private boolean holds(Player p, int wave) {
        for (ItemStack s : p.getInventory().getContents()) {
            if (isRadio(s) && wave(s) == wave) return true;
        }
        return false;
    }

    private boolean nearPlaced(Player p, int wave, Location from, int range) {
        for (String id : data.getKeys(false)) {
            if (data.getInt(id) != wave || !id.startsWith(p.getWorld().getName() + ",")) continue;
            Location l = location(p.getWorld(), id);
            if (l.distanceSquared(p.getLocation()) > 256) continue;
            if (from == null || l.distanceSquared(from) <= (double) range * range) return true;
        }
        return false;
    }

    private void deliver(Player p, int wave, Component text) {
        p.sendMessage(Component.text("[Волна " + wave + "] ", NamedTextColor.AQUA).append(text));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.6f);
    }

    // ---------- настройки ----------

    private boolean allowed(Player p, String id) {
        String owner = extra.getString(id + ".owner", "");
        return owner.isEmpty() || owner.equals(p.getUniqueId().toString()) || p.isOp();
    }

    private void openSettings(Player p, Block b) {
        if (!allowed(p, id(b))) {
            p.sendActionBar(Component.text("Настраивать может только хозяин радио", NamedTextColor.RED));
            return;
        }
        Settings holder = new Settings(b);
        holder.inventory = plugin.getServer().createInventory(holder, 27, Component.text("Настройки радио"));
        draw(holder);
        p.openInventory(holder.inventory);
    }

    private void draw(Settings menu) {
        String id = id(menu.block);
        int sign = extra.getInt(id + ".sign", 0);
        String name = extra.getString(id + ".name", "");
        String[] signs = {"анонимно", "ник игрока", "название станции"};
        menu.inventory.setItem(10, button(Material.RED_DYE, "Радиус −50"));
        menu.inventory.setItem(11, button(Material.SPYGLASS, "Радиус: " + placedRange(id),
                "Максимум: " + range(placedTier(id), antennas(id))));
        menu.inventory.setItem(12, button(Material.LIME_DYE, "Радиус +50"));
        menu.inventory.setItem(14, button(extra.getInt(id + ".keep", 1) == 1 ? Material.ENDER_CHEST : Material.GLASS_BOTTLE,
                "Сохранять волну: " + (extra.getInt(id + ".keep", 1) == 1 ? "да" : "нет")));
        menu.inventory.setItem(16, button(Material.NAME_TAG, "Подпись: " + signs[sign],
                "Название: " + (name.isEmpty() ? "не задано" : name), "Задать: /rname Мой магазин"));
        menu.inventory.setItem(22, button(Material.NOTE_BLOCK, "Волна: " + data.getInt(id), "Нажмите, чтобы переключить"));
        int tier = placedTier(id);
        int antennaLimit = tier == 4 ? MAX_NETHERITE_ANTENNAS : tier == 3 ? MAX_DIAMOND_ANTENNAS : 0;
        if (antennaLimit > 0) {
            menu.inventory.setItem(4, button(Material.LIGHTNING_ROD,
                    (tier == 4 ? "Железные антенны: " : "Обычные антенны: ")
                            + antennas(id) + "/" + antennaLimit,
                    tier == 4 ? "+250 блоков за каждую" : "+100 блоков за каждую",
                    "Устанавливаются ПКМ по модели радио"));
        }
        if (tier == 4) {
            int discovered = extra.getInt(id + ".signal", 0);
            menu.inventory.setItem(6, button(Material.ENDER_EYE,
                    antennas(id) > 0 ? "Космические сигналы: приём открыт" : "Космические сигналы: нет приёма",
                    antennas(id) > 0 ? "Фрагмент " + (discovered % SPACE_SIGNALS.length + 1) + "/" + SPACE_SIGNALS.length + " · нажмите, чтобы прослушать" : "Установите хотя бы одну железную антенну"));
        }
    }

    private ItemStack button(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.itemName(Component.text(name, NamedTextColor.YELLOW));
            m.lore(java.util.Arrays.stream(lore).map(line -> (Component) Component.text(line, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)).toList());
        });
        return stack;
    }

    @EventHandler
    public void onSettingsClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Settings menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        String id = id(menu.block);
        if (!placed(menu.block) || !allowed(p, id)) {
            plugin.getServer().getScheduler().runTask(plugin, () -> p.closeInventory());
            return;
        }
        int max = range(placedTier(id), antennas(id));
        switch (e.getSlot()) {
            case 10 -> extra.set(id + ".range", Math.max(50, placedRange(id) - 50));
            case 12 -> {
                int next = placedRange(id) + 50;
                extra.set(id + ".range", next >= max ? 0 : next); // 0 = всегда максимум
            }
            case 14 -> extra.set(id + ".keep", 1 - extra.getInt(id + ".keep", 1));
            case 16 -> extra.set(id + ".sign", (extra.getInt(id + ".sign", 0) + 1) % 3);
            case 22 -> data.set(id, data.getInt(id) % 20 + 1);
            case 6 -> {
                if (placedTier(id) != 4 || antennas(id) == 0) return;
                int discovered = extra.getInt(id + ".signal", 0);
                p.sendMessage(Component.text("[НЕИЗВЕСТНАЯ ЧАСТОТА] ", NamedTextColor.DARK_PURPLE)
                        .append(Component.text(SPACE_SIGNALS[discovered % SPACE_SIGNALS.length], NamedTextColor.WHITE)));
                extra.set(id + ".signal", (discovered + 1) % SPACE_SIGNALS.length);
            }
            default -> {
                return;
            }
        }
        save();
        draw(menu);
    }

    @EventHandler
    public void onSettingsDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Settings) e.setCancelled(true);
    }

    // /rname: название станции для радио в руке или ближайшего поставленного
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || args.length == 0) return false;
        String name = String.join(" ", args);
        if (name.length() > 24) name = name.substring(0, 24);
        ItemStack held = p.getInventory().getItemInMainHand();
        if (isRadio(held)) {
            withSettings(held, number(held, "range", 0), number(held, "keep", 1), 2, name);
        } else {
            String found = null;
            for (String id : data.getKeys(false)) {
                if (id.startsWith(p.getWorld().getName() + ",")
                        && location(p.getWorld(), id).distanceSquared(p.getLocation()) <= 16 && allowed(p, id)) found = id;
            }
            if (found == null) {
                p.sendMessage(Component.text("Возьмите радио или подойдите к своему", NamedTextColor.RED));
                return true;
            }
            extra.set(found + ".name", name);
            extra.set(found + ".sign", 2);
            save();
        }
        p.sendMessage(Component.text("Станция: " + name, NamedTextColor.GREEN));
        return true;
    }
}
