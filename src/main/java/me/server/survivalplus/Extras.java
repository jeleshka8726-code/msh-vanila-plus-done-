package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.block.data.Ageable;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Extras implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final Map<UUID, Long> rtpTime = new HashMap<>();
    private static final class RtpMenu implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }

    Extras(SurvivalPlus plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (command.getName().equalsIgnoreCase("sit")) sit(p);
        else openRtpMenu(p);
        return true;
    }

    private void openRtpMenu(Player p) {
        RtpMenu holder = new RtpMenu();
        holder.inv = Bukkit.createInventory(holder, 27, Component.text("Случайная телепортация", NamedTextColor.GOLD));
        holder.inv.setItem(11, menuItem(Material.NETHERRACK, "§cНезер", "§7Найти безопасное место в Незере"));
        holder.inv.setItem(15, menuItem(Material.GRASS_BLOCK, "§aОбычный мир", "§7Найти безопасное место в обычном мире"));
        holder.inv.setItem(22, menuItem(Material.BARRIER, "§cЗакрыть", "§7Вернуться в игру"));
        p.openInventory(holder.inv);
    }

    private ItemStack menuItem(Material type, String name, String lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name); meta.setLore(List.of(lore));
        item.setItemMeta(meta); return item;
    }

    @EventHandler public void onRtpClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof RtpMenu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getRawSlot();
        if (slot == 22) { p.closeInventory(); return; }
        if (slot == 11) { p.closeInventory(); teleport(p, World.Environment.NETHER); }
        if (slot == 15) { p.closeInventory(); teleport(p, World.Environment.NORMAL); }
    }
    @EventHandler public void onRtpDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof RtpMenu) e.setCancelled(true);
    }

    private void teleport(Player p, World.Environment environment) {
        long now = System.currentTimeMillis();
        long last = rtpTime.getOrDefault(p.getUniqueId(), 0L);
        if (now - last < 300_000L) {
            p.sendMessage(Component.text("Телепорт доступен раз в 5 минут.", NamedTextColor.YELLOW)); return;
        }
        World world = Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == environment).findFirst().orElse(null);
        if (world == null) {
            p.sendMessage(Component.text("Мир этого измерения не найден.", NamedTextColor.RED)); return;
        }
        int radius = Math.max(100, plugin.getConfig().getInt("rtp-radius", 2000));
        int zone = plugin.getConfig().getInt("zone-radius", 0);
        if (zone > 0) radius = Math.min(radius, Math.max(100, (int)(zone * .7)));
        findSafe(p, world, radius, 0);
    }

    private void findSafe(Player p, World world, int radius, int attempt) {
        if (!p.isOnline()) return;
        if (attempt >= 40) {
            p.sendMessage(Component.text("Не удалось найти безопасное место. Попробуйте позже.", NamedTextColor.RED)); return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int x = random.nextInt(-radius, radius + 1), z = random.nextInt(-radius, radius + 1);
        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, error) ->
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) return;
                if (error != null || chunk == null) { findSafe(p, world, radius, attempt + 1); return; }
                int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                Block ground = world.getBlockAt(x, y, z);
                Location dest = new Location(world, x + .5, y + 1.0, z + .5, p.getLocation().getYaw(), p.getLocation().getPitch());
                if (!safe(world, ground, dest) || !world.getWorldBorder().isInside(dest)) {
                    findSafe(p, world, radius, attempt + 1); return;
                }
                p.teleportAsync(dest).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (ok && p.isOnline()) {
                        rtpTime.put(p.getUniqueId(), System.currentTimeMillis());
                        p.sendMessage(Component.text("Вы телепортированы в безопасное место!", NamedTextColor.GREEN));
                    } else if (p.isOnline()) findSafe(p, world, radius, attempt + 1);
                }));
            })
        );
    }

    private boolean safe(World world, Block ground, Location feet) {
        Material g = ground.getType();
        if (!g.isSolid() || g.isAir() || dangerous(g)) return false;
        Block body = world.getBlockAt(feet), head = body.getRelative(0, 1, 0);
        return body.isPassable() && head.isPassable()
                && !dangerous(body.getType()) && !dangerous(head.getType())
                && body.getType() != Material.POWDER_SNOW && head.getType() != Material.POWDER_SNOW;
    }
    private boolean dangerous(Material m) {
        String n = m.name();
        return m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE ||
                m == Material.MAGMA_BLOCK || m == Material.CACTUS || m == Material.CAMPFIRE ||
                m == Material.SOUL_CAMPFIRE || m == Material.SWEET_BERRY_BUSH ||
                m == Material.WITHER_ROSE || m == Material.POWDER_SNOW ||
                n.contains("PORTAL") || n.contains("MINECART");
    }

    private void sit(Player p) {
        if (p.isInsideVehicle() || !p.getLocation().subtract(0, .1, 0).getBlock().getType().isSolid()) return;
        ItemDisplay seat = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> d.setPersistent(false));
        seat.addPassenger(p);
    }
    @EventHandler public void onDismount(EntityDismountEvent e) {
        if (e.getDismounted() instanceof ItemDisplay seat && !seat.isPersistent())
            plugin.getServer().getScheduler().runTask(plugin, seat::remove);
    }
    @EventHandler(ignoreCancelled = true) public void onDrop(BlockDropItemEvent e) {
        if (!(e.getBlockState().getBlockData() instanceof Ageable crop) || crop.getAge() < crop.getMaximumAge()) return;
        Material type = e.getBlockState().getType();
        Material seed = switch (type) {
            case WHEAT -> Material.WHEAT_SEEDS; case CARROTS -> Material.CARROT; case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT_SEEDS; case NETHER_WART -> Material.NETHER_WART; default -> null;
        };
        if (seed == null) return;
        for (Item item : e.getItems()) {
            ItemStack stack = item.getItemStack(); if (stack.getType() != seed) continue;
            if (stack.getAmount() > 1) { stack.setAmount(stack.getAmount()-1); item.setItemStack(stack); }
            else e.getItems().remove(item);
            crop.setAge(0); Block block = e.getBlock();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (block.getType() == Material.AIR && block.canPlace(crop)) block.setBlockData(crop);
            }); return;
        }
    }
}
