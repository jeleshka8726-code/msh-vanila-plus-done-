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

        private static final String[] NAMES = {"Радио", "Железное радио", "Алмазное радио"};
    private static final double[][] ANTENNA_SPOTS = {{-.35, -.35}, {.35, -.35}, {-.35, .35}, {.35, .35}, {0, 0}};

    private final SurvivalPlus plugin;
    private final NamespacedKey radioKey, tierKey, antennaKey, ironRecipe, diamondRecipe, ironAntennaRecipe, partKey;
    private final File file, extraFile;
    private final YamlConfiguration data, extra; // волна; уровень и антенны

    Radio(SurvivalPlus plugin) {
        this.plugin = plugin;
        radioKey = new NamespacedKey(plugin, "radio");
        tierKey = new NamespacedKey(plugin, "radio_tier");
        antennaKey = new NamespacedKey(plugin, "antenna");
        ironRecipe = new NamespacedKey(plugin, "radio_iron");
        diamondRecipe = new NamespacedKey(plugin, "radio_diamond");
        ironAntennaRecipe = new NamespacedKey(plugin, "antenna_iron");
        partKey = new NamespacedKey(plugin, "antenna_part");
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

        ShapedRecipe antenna = new ShapedRecipe(antennaKey, antenna());
        antenna.shape("III", "ILI", "III");
        antenna.setIngredient('I', Material.IRON_INGOT);
        antenna.setIngredient('L', Material.LIGHTNING_ROD);
        plugin.getServer().addRecipe(antenna);

        // железная антенна: обычная антенна в центре, много железа и алмазы
        ShapedRecipe ironAntenna = new ShapedRecipe(ironAntennaRecipe, antenna(2));
        ironAntenna.shape("BDB", "IXI", "BDB");
        ironAntenna.setIngredient('B', Material.IRON_BLOCK);
        ironAntenna.setIngredient('D', Material.DIAMOND);
        ironAntenna.setIngredient('I', Material.IRON_INGOT);
        ironAntenna.setIngredient('X', Material.LIGHTNING_ROD);
        plugin.getServer().addRecipe(ironAntenna);
    }

    // ---------- предметы ----------

    private static int range(int tier, int bonus) {
        return (tier == 1 ? 150 : tier == 2 ? 250 : 500) + bonus;
    }

    // обычная антенна даёт +100, железная +250
    private int bonus(String id) {
        return 100 * Math.min(extra.getInt(id + ".ant", 0), 5) + 250 * Math.min(extra.getInt(id + ".iron", 0), MAX_IRON);
    }

    // потолок радиуса (config.yml: radio-max-range)
    private int maxRange(String id) {
        return Math.min(range(placedTier(id), bonus(id)), plugin.getConfig().getInt("radio-max-range", 4000));
    }

    // на обычное и железное радио встаёт одна антенна, на алмазное до пяти
    private static final int MAX_IRON = 4;

    private static int maxAntennas(int tier) {
        return tier == 3 ? 5 : 1;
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
                m.setItemModel(new NamespacedKey("survivalplus", tier == 2 ? "radio_iron" : "radio_diamond"));
            }
        });
        return stack;
    }

    ItemStack antenna() {
        return antenna(1);
    }

    ItemStack antenna(int type) {
        ItemStack stack = new ItemStack(Material.LIGHTNING_ROD);
        stack.editMeta(m -> {
            m.itemName(Component.text(type == 1 ? "Антенна" : "Железная антенна",
                    type == 1 ? NamedTextColor.GOLD : NamedTextColor.AQUA));
            m.lore(List.of(Component.text("+" + (type == 1 ? 100 : 250) + " блоков к дальности", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("ПКМ по поставленному радио", NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)));
            m.setItemModel(new NamespacedKey("survivalplus", type == 1 ? "antenna" : "antenna_iron"));
            m.getPersistentDataContainer().set(antennaKey, PersistentDataType.INTEGER, type);
        });
        return stack;
    }

    // на алмазном радио железная антенна стоит с короткой ножкой
    private ItemStack placedAntenna(int type) {
        ItemStack stack = new ItemStack(Material.LIGHTNING_ROD);
        stack.editMeta(m -> m.setItemModel(new NamespacedKey("survivalplus", type == 1 ? "antenna" : "antenna_iron_s")));
        return stack;
    }

    private int antennaType(ItemStack s) {
        return s.getItemMeta().getPersistentDataContainer().getOrDefault(antennaKey, PersistentDataType.INTEGER, 1);
    }

    // удлинитель на корпусе обычного и железного радио
    private ItemStack extension(int tier, int type) {
        ItemStack stack = new ItemStack(Material.LIGHTNING_ROD);
        stack.editMeta(m -> m.setItemModel(new NamespacedKey("survivalplus",
                "ext_t" + tier + "_" + (type == 1 ? "c" : "i"))));
        return stack;
    }

    private boolean isRadio(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(radioKey);
    }

    private boolean isAntenna(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(antennaKey);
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
        return effective(extra.getInt(id + ".range", 0), maxRange(id));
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
        ItemStack middle = e.getInventory().getMatrix()[4];
        if (recipe.getKey().equals(antennaKey) && isAntenna(middle)) { // готовая антенна не годится на громоотвод
            e.getInventory().setResult(null);
            return;
        }
        if (recipe.getKey().equals(ironAntennaRecipe)) {
            e.getInventory().setResult(isAntenna(middle) && antennaType(middle) == 1 ? antenna(2) : null);
            return;
        }
        int need = recipe.getKey().equals(ironRecipe) ? 1 : recipe.getKey().equals(diamondRecipe) ? 2 : 0;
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
        if (key.equals(ironRecipe) || key.equals(diamondRecipe) || key.equals(ironAntennaRecipe)
                || key.equals(antennaKey)) e.setCancelled(true);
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
        return extra.getInt(id + ".ant", 0) + extra.getInt(id + ".iron", 0);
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
        spawnModel(at, stack, scale, yaw, id, false);
    }

    private void spawnModel(Location at, ItemStack stack, float scale, float yaw, String id, boolean part) {
        at.getWorld().spawn(at, ItemDisplay.class, d -> {
            if (part) d.getPersistentDataContainer().set(partKey, PersistentDataType.INTEGER, 1);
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
        float step = tier == 3 ? 90f : 45f;
        float snapped = Math.round(yaw / step) * step;
        extra.set(id + ".yaw", (double) snapped);
        save();
        spawnModel(b.getLocation().add(0.5, 0.5, 0.5), create(tier, 1), 1f, snapped, id);
        b.getWorld().spawn(b.getLocation().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(tier == 1 ? 0.8f : tier == 2 ? 0.9f : 1.02f);
            i.setInteractionHeight(tier == 1 ? 0.6f : tier == 2 ? 0.65f : 0.9f);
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
        extra.set(id + ".iron", 0);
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
            int tier = placedTier(id);
            int type = antennaType(held);
            int regular = extra.getInt(id + ".ant", 0);
            int iron = extra.getInt(id + ".iron", 0);
            int total = regular + iron;
            if (tier == 3) {
                if (total >= maxAntennas(3)) {
                    p.sendActionBar(Component.text("Больше антенн не поставить (максимум 5)", NamedTextColor.RED));
                    return;
                }
                if (type == 2 && iron >= MAX_IRON) {
                    p.sendActionBar(Component.text("Железных антенн не больше " + MAX_IRON, NamedTextColor.RED));
                    return;
                }
                Location at = b.getLocation().add(0.5 + ANTENNA_SPOTS[total][0], 0.875 + 0.5, 0.5 + ANTENNA_SPOTS[total][1]);
                spawnModel(at, placedAntenna(type), 1f, 0f, id, true);
            } else {
                if (total >= 1) {
                    int installed = regular > 0 ? 1 : 2;
                    if (installed == type) {
                        p.sendActionBar(Component.text("Такая антенна уже стоит", NamedTextColor.RED));
                        return;
                    }
                    // замена: старая антенна снимается и выпадает
                    clearAntennas(b);
                    extra.set(id + ".ant", 0);
                    extra.set(id + ".iron", 0);
                    b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 1, 0.5), antenna(installed));
                }
                spawnModel(b.getLocation().add(0.5, 0.5, 0.5), extension(tier, type), 1f,
                        (float) extra.getDouble(id + ".yaw", 0), id, true);
            }
            String slot = type == 1 ? ".ant" : ".iron";
            extra.set(id + slot, extra.getInt(id + slot, 0) + 1);
            save();
            if (p.getGameMode() != GameMode.CREATIVE) held.setAmount(held.getAmount() - 1);
            p.sendActionBar(Component.text("Антенна установлена · дальность " + placedRange(id), NamedTextColor.GOLD));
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

    private void clearAntennas(Block b) {
        for (Entity near : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1, 0.5), 1, 1.5, 1)) {
            if (b.equals(radioBlock(near)) && near.getPersistentDataContainer().has(partKey)) near.remove();
        }
    }

    private void remove(Block b, boolean drop) {
        String id = id(b);
        List<ItemStack> drops = new ArrayList<>();
        int keep = extra.getInt(id + ".keep", 1);
        drops.add(withSettings(create(placedTier(id), keep == 1 ? data.getInt(id, 1) : 1),
                extra.getInt(id + ".range", 0), keep, extra.getInt(id + ".sign", 0),
                extra.getString(id + ".name", "")));
        for (int i = 0; i < Math.min(extra.getInt(id + ".ant", 0), 5); i++) drops.add(antenna(1));
        for (int i = 0; i < Math.min(extra.getInt(id + ".iron", 0), MAX_IRON); i++) drops.add(antenna(2));
        for (Entity near : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1, 0.5), 1, 1.5, 1)) {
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
        holder.inventory = plugin.getServer().createInventory(holder, 27, Style.title("radio", "Настройки радио"));
        draw(holder);
        p.openInventory(holder.inventory);
    }

    private void draw(Settings menu) {
        String id = id(menu.block);
        int sign = extra.getInt(id + ".sign", 0);
        String name = extra.getString(id + ".name", "");
        String[] signs = {"анонимно", "ник игрока", "название станции"};
        menu.inventory.setItem(10, Style.button("r_minus", "Радиус −50"));
        menu.inventory.setItem(11, Style.button("r_range", "Радиус: " + placedRange(id),
                "Максимум: " + maxRange(id)));
        menu.inventory.setItem(12, Style.button("r_plus", "Радиус +50"));
        menu.inventory.setItem(14, Style.button(extra.getInt(id + ".keep", 1) == 1 ? "r_keep_on" : "r_keep_off",
                "Сохранять волну: " + (extra.getInt(id + ".keep", 1) == 1 ? "да" : "нет")));
        menu.inventory.setItem(16, Style.button("r_sign", "Подпись: " + signs[sign],
                "Название: " + (name.isEmpty() ? "не задано" : name), "Задать: /rname Мой магазин"));
        menu.inventory.setItem(22, Style.button("r_wave", "Волна: " + data.getInt(id), "Нажмите, чтобы переключить"));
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
        int max = maxRange(id);
        switch (e.getSlot()) {
            case 10 -> extra.set(id + ".range", Math.max(50, placedRange(id) - 50));
            case 12 -> {
                int next = placedRange(id) + 50;
                extra.set(id + ".range", next >= max ? 0 : next); // 0 = всегда максимум
            }
            case 14 -> extra.set(id + ".keep", 1 - extra.getInt(id + ".keep", 1));
            case 16 -> extra.set(id + ".sign", (extra.getInt(id + ".sign", 0) + 1) % 3);
            case 22 -> data.set(id, data.getInt(id) % 20 + 1);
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
