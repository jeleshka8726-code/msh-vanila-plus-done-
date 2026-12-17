package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.entity.Player;
import org.bukkit.entity.ItemDisplay;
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

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// фанатские механики по мотивам MineShield IV
final class Lore implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final NamespacedKey brushKey, radioKey;
    private final Map<Location, String> touched = new HashMap<>(); // сбрасывается при рестарте

    Lore(SurvivalPlus plugin) {
        this.plugin = plugin;
        brushKey = new NamespacedKey(plugin, "brush");
        radioKey = new NamespacedKey(plugin, "radio");

        ShapelessRecipe brush = new ShapelessRecipe(brushKey, item(Material.BRUSH, brushKey, "Светящаяся кисть"));
        brush.addIngredient(Material.BRUSH);
        brush.addIngredient(Material.GLOWSTONE_DUST);
        plugin.getServer().addRecipe(brush);

        ShapelessRecipe radio = new ShapelessRecipe(radioKey, item(Material.NOTE_BLOCK, radioKey, "Радио"));
        radio.addIngredient(Material.IRON_INGOT);
        radio.addIngredient(Material.COPPER_INGOT);
        radio.addIngredient(Material.REDSTONE);
        plugin.getServer().addRecipe(radio);

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::zone, 40L, 40L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::glow, 20L, 4L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::invisible, 6000L, 6000L); // раз в 5 минут
        file = new File(plugin.getDataFolder(), "radios.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    // поставленные радио: "мир,x,y,z" -> волна
    private final File file;
    private final YamlConfiguration data;

    private String id(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean placed(Block b) {
        return data.contains(id(b));
    }

    private void set(Block b, Integer wave) {
        data.set(id(b), wave);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Не удалось сохранить radios.yml: " + ex.getMessage());
        }
    }

    // есть ли рядом радио на этой волне
    private boolean near(Player p, int wave, double distance) {
        for (String key : data.getKeys(false)) {
            String[] k = key.split(",");
            if (!k[0].equals(p.getWorld().getName()) || (wave != 0 && data.getInt(key) != wave)) continue;
            Location l = new Location(p.getWorld(), Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
            if (l.distanceSquared(p.getLocation()) <= distance * distance) return true;
        }
        return false;
    }

    private int nearestWave(Player p) {
        for (int wave = 1; wave <= 20; wave++) if (near(p, wave, 4)) return wave;
        return 0;
    }

    private Block radioBlock(Entity entity) {
        String id = entity.getPersistentDataContainer().get(radioKey, PersistentDataType.STRING);
        if (id == null) return null;
        String[] k = id.split(",");
        return entity.getWorld().getBlockAt(Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
    }

    // ПКМ по радио меняет волну
    @EventHandler
    public void onUse(PlayerInteractEntityEvent e) {
        Block b = radioBlock(e.getRightClicked());
        if (b == null || e.getHand() != EquipmentSlot.HAND || !placed(b)) return;
        e.setCancelled(true);
        int next = data.getInt(id(b)) % 20 + 1;
        set(b, next);
        e.getPlayer().sendActionBar(Component.text("Волна " + next, NamedTextColor.AQUA));
    }

    // удар по радио подбирает его (приваты проверяются через BlockBreakEvent)
    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        Block b = radioBlock(e.getAttacked());
        if (b == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!placed(b) || !new BlockBreakEvent(b, p).callEvent()) return;
        int wave = data.getInt(id(b));
        for (Entity near : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.6, 0.6, 0.6)) {
            if (b.equals(radioBlock(near))) near.remove();
        }
        set(b, null);
        if (p.getGameMode() == GameMode.CREATIVE) return;
        ItemStack drop = item(Material.NOTE_BLOCK, radioKey, "Радио");
        drop.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, wave));
        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.2, 0.5), drop);
    }

    // радио из прошлой версии (нотный блок) ломается без остатков
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOldRadioBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (b.getType() != Material.NOTE_BLOCK || !placed(b)) return;
        e.setDropItems(false);
        for (Entity near : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.3, 0.3, 0.3)) {
            if (near.getPersistentDataContainer().has(radioKey)) near.remove();
        }
        set(b, null);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            b.getWorld().dropItemNaturally(b.getLocation(), item(Material.NOTE_BLOCK, radioKey, "Радио"));
        }
    }

    // вместо блока ставится модель приёмника и невидимая зона клика
    private void skin(Block b, float yaw) {
        String id = id(b);
        b.getWorld().spawn(b.getLocation().add(0.5, 0.5, 0.5), ItemDisplay.class, d -> {
            d.setItemStack(item(Material.NOTE_BLOCK, radioKey, "Радио"));
            d.getPersistentDataContainer().set(radioKey, PersistentDataType.STRING, id);
            d.setRotation(Math.round(yaw / 45f) * 45f, 0); // лицом к игроку
        });
        b.getWorld().spawn(b.getLocation().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(0.8f);
            i.setInteractionHeight(0.6f);
            i.getPersistentDataContainer().set(radioKey, PersistentDataType.STRING, id);
        });
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (b.getType() == Material.NOTE_BLOCK) b.setType(Material.AIR);
        });
    }

    private ItemStack item(Material material, NamespacedKey key, String name) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta((ItemMeta m) -> {
            m.itemName(Component.text(name, NamedTextColor.AQUA));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 1);
            if (key.equals(brushKey)) {
                m.setItemModel(new NamespacedKey("survivalplus", "brush"));
                m.setEnchantmentGlintOverride(true);
            }
            if (key.equals(radioKey)) {
                var cmd = m.getCustomModelDataComponent();
                cmd.setStrings(List.of("radio"));
                m.setCustomModelDataComponent(cmd);
            }
        });
        return stack;
    }

    private boolean is(ItemStack s, NamespacedKey key) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(key);
    }

    // канал хранится в самом радио
    private int channel(ItemStack radio) {
        return radio.getItemMeta().getPersistentDataContainer().get(radioKey, PersistentDataType.INTEGER);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
        if (is(e.getItemInHand(), radioKey)) {
            set(e.getBlockPlaced(), channel(e.getItemInHand()));
            skin(e.getBlockPlaced(), e.getPlayer().getYaw());
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        Block block = e.getClickedBlock();

        if (is(held, radioKey) && e.getAction() == Action.RIGHT_CLICK_AIR) {
            int next = channel(held) % 20 + 1;
            held.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, next));
            p.sendActionBar(Component.text("Волна " + next, NamedTextColor.AQUA));
        } else if (is(held, brushKey) && e.getAction() == Action.RIGHT_CLICK_BLOCK && block != null) {
            String who = touched.get(block.getLocation());
            p.sendMessage(Component.text(who == null ? "Следов нет..." : "Отпечатки: " + who, NamedTextColor.YELLOW));
        } else if (block != null && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            touched.put(block.getLocation(), p.getName());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || args.length == 0) return false;
        ItemStack held = p.getInventory().getItemInMainHand();
        int wave = is(held, radioKey) ? channel(held) : nearestWave(p);
        if (wave == 0) {
            p.sendMessage(Component.text("Возьмите радио в руку или подойдите к нему", NamedTextColor.RED));
            return true;
        }
        broadcast(wave, String.join(" ", args));
        return true;
    }

    // сообщения анонимные; слышат все, у кого есть радио на этой волне
    private void broadcast(int wave, String text) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boolean hears = near(p, wave, 16);
            for (ItemStack s : p.getInventory().getContents()) {
                if (is(s, radioKey) && channel(s) == wave) hears = true;
            }
            if (!hears) continue;
            p.sendMessage(Component.text("[Волна " + wave + "] " + text, NamedTextColor.AQUA));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.6f);
        }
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
        boolean brush = is(old, brushKey);
        if ((!brush && !is(old, radioKey)) || !old.getItemMeta().hasDisplayName()) return;
        ItemStack fresh = brush ? item(Material.BRUSH, brushKey, "Светящаяся кисть")
                : item(Material.NOTE_BLOCK, radioKey, "Радио");
        fresh.setAmount(old.getAmount());
        if (!brush) {
            int wave = channel(old);
            fresh.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, wave));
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

    // Невидимка: видно только частицы, иногда морзянка на волне 15
    private void invisible() {
        List<Player> players = new ArrayList<>(plugin.getServer().getOnlinePlayers());
        if (players.isEmpty() || !plugin.getConfig().getBoolean("invisible-one", true)) return;
        Player p = players.get(ThreadLocalRandom.current().nextInt(players.size()));
        Location start = p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(-6));
        for (int i = 0; i < 6; i++) {
            Location step = start.clone().add(i * 0.6, 0.1, 0);
            plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> step.getWorld().spawnParticle(Particle.SOUL, step, 3, 0.1, 0, 0.1, 0), i * 10L);
        }
        p.playSound(start, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1f, 0.5f);
        if (ThreadLocalRandom.current().nextInt(3) == 0) broadcast(15, "...-  -..  ..");
    }
}
