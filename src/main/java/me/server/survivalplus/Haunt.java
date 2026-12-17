package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

// события Невидимки и особые предметы
final class Haunt implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final Lore lore;
    private final NamespacedKey key;
    private final List<Consumer<Player>> events = new ArrayList<>();
    private final Map<UUID, Long> quiet = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();

    Haunt(SurvivalPlus plugin, Lore lore) {
        this.plugin = plugin;
        this.lore = lore;
        key = new NamespacedKey(plugin, "secret");
        fill();
        schedule();
    }

    // пауза от 10 минут до 1,5 часа
    private void schedule() {
        long delay = ThreadLocalRandom.current().nextLong(10 * 60 * 20L, 90 * 60 * 20L + 1);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            long now = System.currentTimeMillis();
            List<Player> players = new ArrayList<>(plugin.getServer().getOnlinePlayers());
            players.removeIf(p -> p.getGameMode() == GameMode.SPECTATOR || quiet.getOrDefault(p.getUniqueId(), 0L) > now);
            if (!players.isEmpty() && plugin.getConfig().getBoolean("invisible-one", true)) {
                events.get(random(events.size())).accept(players.get(random(players.size())));
            }
            schedule();
        }, delay);
    }

    private static int random(int bound) {
        return ThreadLocalRandom.current().nextInt(bound);
    }

    private void later(long ticks, Runnable r) {
        plugin.getServer().getScheduler().runTaskLater(plugin, r, ticks);
    }

    private Location behind(Player p, double distance) {
        return p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(-distance));
    }

    private void sound(Player p, Sound s, float pitch) {
        p.playSound(behind(p, 3), s, 1f, pitch);
    }

    private void repeat(Player p, Sound s, float pitch, int times, int gap) {
        for (int i = 0; i < times; i++) later((long) i * gap, () -> sound(p, s, pitch));
    }

    private void effect(Player p, PotionEffectType type, int seconds) {
        p.addPotionEffect(new PotionEffect(type, seconds * 20, 0));
    }

    private void whisper(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.DARK_GRAY));
    }

    private void title(Player p, String text) {
        p.showTitle(Title.title(Component.empty(), Component.text(text, NamedTextColor.DARK_RED)));
    }

    private void particles(Player p, Particle particle, Location at, int count) {
        p.spawnParticle(particle, at, count, 0.3, 0.6, 0.3, 0.01);
    }

    private void fake(Player p, Location at, Material material, int seconds) {
        if (!at.getBlock().getType().isAir()) return;
        p.sendBlockChange(at, material.createBlockData());
        later(seconds * 20L, () -> p.sendBlockChange(at, at.getBlock().getBlockData()));
    }

    // все события не меняют мир и не наносят урон
    private void fill() {
        events.add(p -> repeat(p, Sound.BLOCK_STONE_STEP, 0.8f, 6, 9));
        events.add(p -> sound(p, Sound.AMBIENT_CAVE, 0.7f));
        events.add(p -> { sound(p, Sound.BLOCK_WOODEN_DOOR_OPEN, 0.8f); later(30, () -> sound(p, Sound.BLOCK_WOODEN_DOOR_CLOSE, 0.8f)); });
        events.add(p -> sound(p, Sound.BLOCK_CHEST_OPEN, 0.7f));
        events.add(p -> sound(p, Sound.ENTITY_CREEPER_PRIMED, 1f));
        events.add(p -> repeat(p, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 8, 20));
        events.add(p -> repeat(p, Sound.BLOCK_BELL_USE, 0.5f, 3, 40));
        events.add(p -> repeat(p, Sound.BLOCK_STONE_BREAK, 0.9f, 5, 12));
        events.add(p -> sound(p, Sound.BLOCK_GLASS_BREAK, 0.8f));
        events.add(p -> sound(p, Sound.ENTITY_PLAYER_BREATH, 0.5f));
        events.add(p -> sound(p, Sound.ENTITY_ENDERMAN_STARE, 0.5f));
        events.add(p -> sound(p, Sound.ENTITY_GHAST_AMBIENT, 0.5f));
        events.add(p -> whisper(p, "Не оборачивайся."));
        events.add(p -> whisper(p, "Ты здесь не один."));
        events.add(p -> whisper(p, "Кто-то присоединился... или нет?"));
        events.add(p -> title(p, "Я вижу тебя"));
        events.add(p -> effect(p, PotionEffectType.DARKNESS, 8));
        events.add(p -> effect(p, PotionEffectType.BLINDNESS, 3));
        events.add(p -> effect(p, PotionEffectType.NAUSEA, 8));
        events.add(p -> effect(p, PotionEffectType.SLOWNESS, 5));
        events.add(p -> effect(p, PotionEffectType.GLOWING, 20));
        events.add(p -> { for (int i = 0; i < 8; i++) { int n = i; later(i * 8L, () -> particles(p, Particle.SOUL, behind(p, 8 - n).add(0, 0.2, 0), 3)); } });
        events.add(p -> particles(p, Particle.LARGE_SMOKE, p.getLocation().add(p.getLocation().getDirection().multiply(6)).add(0, 1, 0), 60));
        events.add(p -> particles(p, Particle.SOUL_FIRE_FLAME, behind(p, 4).add(0, 1.6, 0), 20));
        events.add(p -> { p.setPlayerTime(18000, false); later(200, p::resetPlayerTime); });
        events.add(p -> p.getWorld().strikeLightningEffect(behind(p, 20)));
        events.add(p -> fake(p, behind(p, 3).add(0, 1, 0), Material.SKELETON_SKULL, 15));
        events.add(p -> fake(p, behind(p, 2), Material.REDSTONE_WIRE, 20));
        events.add(p -> { lore.broadcast(15, "...-  -..  .."); whisper(p, "Где-то зашипело радио..."); });
        events.add(p -> { sound(p, Sound.ENTITY_ITEM_PICKUP, 0.5f); give(p, secret(2)); whisper(p, "В кармане что-то появилось."); });
    }

    private ItemStack secret(int n) {
        Material material = n == 1 ? Material.SOUL_LANTERN : n == 2 ? Material.PAPER : Material.AMETHYST_SHARD;
        String name = n == 1 ? "Фонарь следопыта" : n == 2 ? "Страница из дневника" : "Осколок тишины";
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.itemName(Component.text(name, NamedTextColor.DARK_AQUA));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, n);
        });
        return stack;
    }

    private void give(Player p, ItemStack stack) {
        p.getInventory().addItem(stack).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
    }

    private int secretOf(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return 0;
        return s.getItemMeta().getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (secretOf(e.getItemInHand()) != 0) e.setCancelled(true);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        int n = secretOf(held);
        if (n == 0) return;
        e.setCancelled(true);
        long now = System.currentTimeMillis();
        if (cooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        cooldown.put(p.getUniqueId(), now + 3000);
        if (n == 1) {
            Player target = null;
            for (Player other : p.getWorld().getPlayers()) {
                if (other != p && (target == null || other.getLocation().distanceSquared(p.getLocation())
                        < target.getLocation().distanceSquared(p.getLocation()))) target = other;
            }
            if (target == null) {
                whisper(p, "Огонь не шевелится...");
                return;
            }
            var way = target.getLocation().toVector().subtract(p.getLocation().toVector()).normalize();
            for (int i = 1; i <= 8; i++) {
                particles(p, Particle.SOUL_FIRE_FLAME, p.getEyeLocation().add(way.clone().multiply(i)), 2);
            }
            cooldown.put(p.getUniqueId(), now + 30_000);
        } else if (n == 2) {
            String[] notes = {
                    "День 3. Следы ведут к моему дому, но их никто не оставлял.",
                    "День 9. На пятнадцатой волне кто-то считает нас.",
                    "День 14. Кисть показала моё имя. Я этот блок не трогал.",
                    "День 21. Если найдёшь осколок, сожми его. Он перестанет тебя слышать.",
                    "Последняя запись. Оно не злое. Ему просто одиноко."};
            whisper(p, notes[random(notes.length)]);
        } else {
            quiet.put(p.getUniqueId(), now + 30 * 60_000L);
            held.setAmount(held.getAmount() - 1);
            whisper(p, "Вокруг стало очень тихо.");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        Player target = args.length > 1 ? plugin.getServer().getPlayerExact(args[1])
                : sender instanceof Player p ? p : null;
        if (target == null) {
            sender.sendMessage("Укажите ник игрока, который сейчас на сервере");
            return true;
        }
        if (command.getName().equals("mevent")) {
            int n;
            try {
                n = args[0].equals("random") ? random(events.size()) + 1 : Integer.parseInt(args[0]);
            } catch (NumberFormatException ex) {
                return false;
            }
            if (n < 1 || n > events.size()) return false;
            events.get(n - 1).accept(target);
            sender.sendMessage("Событие " + n + " для " + target.getName());
            return true;
        }
        ItemStack stack = switch (args[0]) {
            case "brush" -> lore.brush();
            case "radio" -> lore.radio();
            case "radio2" -> lore.radios().create(2, 1);
            case "radio3" -> lore.radios().create(3, 1);
            case "radio4" -> lore.radios().create(4, 1);
            case "antenna" -> lore.radios().antenna();
            case "iron_antenna" -> lore.radios().ironAntenna();
            case "secret1" -> secret(1);
            case "secret2" -> secret(2);
            case "secret3" -> secret(3);
            default -> null;
        };
        if (stack == null) return false;
        give(target, stack);
        sender.sendMessage("Выдано: " + args[0] + " для " + target.getName());
        return true;
    }
}
