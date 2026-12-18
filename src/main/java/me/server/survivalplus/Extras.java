package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.key.Key;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Inventory;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import java.util.List;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

final class Extras implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final Map<UUID, Long> rtpTime = new HashMap<>();

    Extras(SurvivalPlus plugin) {
        this.plugin = plugin;
    }

    private static final class RtpMenu implements org.bukkit.inventory.InventoryHolder {
        Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (command.getName().equalsIgnoreCase("sit")) { sit(p); return true; }
        if (args.length == 0) { openRtpMenu(p); return true; }
        if (args[0].equalsIgnoreCase("nether")) { rtp(p, World.Environment.NETHER); return true; }
        if (args[0].equalsIgnoreCase("normal") || args[0].equalsIgnoreCase("overworld")) {
            rtp(p, World.Environment.NORMAL); return true;
        }
        openRtpMenu(p);
        return true;
    }

    private void openRtpMenu(Player p) {
        RtpMenu menu = new RtpMenu();
        menu.inventory = plugin.getServer().createInventory(menu, 27,
                Component.text().append(Component.text("\uF001\uE002\uF002", NamedTextColor.WHITE)
                        .font(Key.key("survivalplus", "rtp")))
                        .append(Component.text("СЛУЧАЙНЫЙ ТЕЛЕПОРТ", NamedTextColor.WHITE)).build());
        ItemStack normal = new ItemStack(Material.GRASS_BLOCK);
        normal.editMeta(m -> { m.itemName(Component.text("Обычный мир", NamedTextColor.WHITE));
            m.lore(List.of(Component.text("Найти безопасное место", NamedTextColor.WHITE)));
            m.setItemModel(new NamespacedKey("survivalplus", "icon_rtp")); });
        ItemStack nether = new ItemStack(Material.NETHERRACK);
        nether.editMeta(m -> { m.itemName(Component.text("Незер", NamedTextColor.WHITE));
            m.lore(List.of(Component.text("Найти безопасное место в Незере", NamedTextColor.WHITE)));
            m.setItemModel(new NamespacedKey("survivalplus", "icon_rtp_nether")); });
        menu.inventory.setItem(11, normal);
        menu.inventory.setItem(15, nether);
        p.openInventory(menu.inventory);
    }

    @EventHandler
    public void onRtpMenuClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof RtpMenu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        World.Environment env = e.getSlot() == 11 ? World.Environment.NORMAL :
                e.getSlot() == 15 ? World.Environment.NETHER : null;
        if (env == null) return;
        p.closeInventory();
        rtp(p, env);
    }

    @EventHandler
    public void onRtpMenuDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof RtpMenu) e.setCancelled(true);
    }

    private void sit(Player p) {
        if (p.isInsideVehicle() || !p.getLocation().subtract(0, 0.1, 0).getBlock().getType().isSolid()) return;
        ItemDisplay seat = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> d.setPersistent(false));
        seat.addPassenger(p);
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (e.getDismounted() instanceof ItemDisplay seat && !seat.isPersistent()) {
            plugin.getServer().getScheduler().runTask(plugin, seat::remove);
        }
    }

    private void rtp(Player p, World.Environment environment) {
        World world = plugin.getServer().getWorlds().stream()
                .filter(w -> w.getEnvironment() == environment).findFirst().orElse(null);
        if (world == null) { say(p, "Мир для телепортации не найден", NamedTextColor.RED); return; }
        long now = System.currentTimeMillis();
        if (now - rtpTime.getOrDefault(p.getUniqueId(), 0L) < 300_000L) {
            say(p, "Телепорт доступен раз в 5 минут", NamedTextColor.YELLOW); return;
        }
        int radius = Math.max(100, plugin.getConfig().getInt("rtp-radius", 2000));
        int zone = plugin.getConfig().getInt("zone-radius", 0);
        if (environment == World.Environment.NORMAL && zone > 0) radius = Math.min(radius, (int)(zone * .7));
        final int searchRadius = radius;
        say(p, "Ищем безопасное место...", NamedTextColor.YELLOW);
        findSafe(p, world, searchRadius, 0);
    }

    private void findSafe(Player p, World world, int radius, int attempt) {
        if (!p.isOnline()) return;
        if (attempt >= 40) { say(p, "Не удалось найти безопасное место. Попробуйте позже.", NamedTextColor.RED); return; }
        int x = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
        int z = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
        if (!world.getWorldBorder().isInside(new Location(world, x, world.getMinHeight() + 1, z))) {
            findSafe(p, world, radius, attempt + 1); return;
        }
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk ->
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) return;
                int y;
                if (world.getEnvironment() == World.Environment.NETHER) {
                    // В Незере ищем пригодный пол в открытых пещерах/карманах, а не на бедроковой крыше.
                    y = -1;
                    int min = world.getMinHeight() + 2;
                    int max = Math.min(world.getMaxHeight() - 3, 120);
                    for (int scan = 0; scan < 24; scan++) {
                        int candidate = ThreadLocalRandom.current().nextInt(min, max + 1);
                        Block candidateFloor = world.getBlockAt(x, candidate, z);
                        Block candidateFeet = world.getBlockAt(x, candidate + 1, z);
                        Block candidateHead = world.getBlockAt(x, candidate + 2, z);
                        if (candidateFloor.getType().isSolid() && candidateFeet.isPassable()
                                && candidateHead.isPassable() && !candidateFeet.isLiquid()
                                && !candidateHead.isLiquid()) { y = candidate; break; }
                    }
                    if (y < 0) { findSafe(p, world, radius, attempt + 1); return; }
                } else {
                    y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                }
                Block floor = world.getBlockAt(x, y, z);
                Block feet = world.getBlockAt(x, y + 1, z);
                Block head = world.getBlockAt(x, y + 2, z);
                Material ground = floor.getType();
                boolean safeGround = ground.isSolid() && !ground.isAir()
                        && ground != Material.MAGMA_BLOCK && ground != Material.CACTUS
                        && ground != Material.CAMPFIRE && ground != Material.SOUL_CAMPFIRE
                        && ground != Material.FIRE && ground != Material.SOUL_FIRE
                        && ground != Material.LAVA && ground != Material.WATER;
                boolean clear = feet.isPassable() && head.isPassable();
                boolean safe = safeGround && clear && !feet.isLiquid() && !head.isLiquid()
                        && world.getWorldBorder().isInside(new Location(world, x + .5, y + 1, z + .5));
                if (!safe) { findSafe(p, world, radius, attempt + 1); return; }
                rtpTime.put(p.getUniqueId(), System.currentTimeMillis());
                p.teleportAsync(new Location(world, x + .5, y + 1, z + .5));
                say(p, "Вы телепортированы!", NamedTextColor.GREEN);
            })
        ).exceptionally(ex -> {
            plugin.getServer().getScheduler().runTask(plugin, () -> findSafe(p, world, radius, attempt + 1));
            return null;
        });
    }

    // сломал спелый урожай: он сажается заново за счёт одного семени из дропа
    @EventHandler(ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        if (!(e.getBlockState().getBlockData() instanceof Ageable crop) || crop.getAge() < crop.getMaximumAge()) return;
        Material type = e.getBlockState().getType();
        Material seed = switch (type) {
            case WHEAT -> Material.WHEAT_SEEDS;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT_SEEDS;
            case NETHER_WART -> Material.NETHER_WART;
            default -> null;
        };
        if (seed == null) return;
        for (Item item : e.getItems()) {
            ItemStack stack = item.getItemStack();
            if (stack.getType() != seed) continue;
            if (stack.getAmount() > 1) {
                stack.setAmount(stack.getAmount() - 1);
                item.setItemStack(stack);
            } else {
                e.getItems().remove(item);
            }
            crop.setAge(0);
            Block block = e.getBlock();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (block.getType() == Material.AIR && block.canPlace(crop)) block.setBlockData(crop);
            });
            return;
        }
    }

    private void say(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }
}
