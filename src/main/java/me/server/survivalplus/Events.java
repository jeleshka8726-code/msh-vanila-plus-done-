package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Lightable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// события в духе MineShield III: барьер, вирус, радиация и снежная буря (сюжета нет, только события)
final class Events implements Listener, CommandExecutor, TabCompleter {
    static final String[] KINDS = {"barrier", "virus", "radiation", "blizzard"};
    private static final String[] PERKS = {"FALL", "SPEED", "NIGHT", "JUMP"};
    private static final double NO_BORDER = 59_999_968;

    private final SurvivalPlus plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<UUID, String> infected = new HashMap<>();
    private final Map<UUID, Long> since = new HashMap<>();
    private final Map<UUID, Long> immune = new HashMap<>(); // после лечения, до рестарта
    private final Set<UUID> announced = new HashSet<>();
    private final Set<UUID> snowing = new HashSet<>(); // у кого дождь заменён метелью
    private long ticks;
    private int lastAnnounce = Integer.MAX_VALUE;

    Events(SurvivalPlus plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "events.yml");
        data = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection list = data.getConfigurationSection("virus.infected");
        if (list != null) {
            for (String key : list.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(key);
                    infected.put(id, list.getString(key, "FALL"));
                    since.put(id, data.getLong("virus.since." + key, System.currentTimeMillis()));
                } catch (IllegalArgumentException ignored) {
                    // битая запись, пропускаем
                }
            }
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::second, 20L, 20L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::snow, 20L, 2L);
    }

    // ---------- общее ----------

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить events.yml: " + e.getMessage());
        }
    }

    private World world() {
        return plugin.getServer().getWorlds().get(0);
    }

    private double cfg(String path, double def) {
        return plugin.getConfig().getDouble("events." + path, def);
    }

    private static double rnd() {
        return ThreadLocalRandom.current().nextDouble();
    }

    private static boolean alive(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private void effect(Player p, PotionEffectType type, int ticks) {
        p.addPotionEffect(new PotionEffect(type, ticks, 0, false, false));
    }

    private void second() {
        ticks++;
        try {
            virus();
            if (ticks % 2 == 0) {
                radiation();
                blizzard();
            }
            if (ticks % 60 == 0) {
                barrier();
                save();
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Ошибка в событиях: " + e);
        }
    }

    // ---------- барьер ----------

    private boolean barrierActive() {
        return world().getWorldBorder().getSize() < 1_000_000;
    }

    private void barrierOn(int radius) {
        WorldBorder border = world().getWorldBorder();
        border.setCenter(world().getSpawnLocation());
        border.setSize(radius * 2.0);
        border.setWarningDistance(10);
        data.set("barrier.target", 0);
        save();
    }

    private void barrierOff() {
        world().getWorldBorder().setSize(NO_BORDER);
        data.set("barrier.target", 0);
        save();
    }

    // раз в минуту барьер немного отодвигается к целевому радиусу
    private void barrier() {
        double target = data.getDouble("barrier.target", 0);
        if (target <= 0 || !barrierActive()) return;
        WorldBorder border = world().getWorldBorder();
        double radius = border.getSize() / 2;
        if (radius >= target) {
            data.set("barrier.target", 0);
            return;
        }
        border.setSize(Math.min(target, radius + data.getDouble("barrier.per-minute", 5)) * 2);
    }

    // ---------- вирус ----------

    private void virus() {
        if (infected.isEmpty()) return;
        boolean active = data.getBoolean("virus.active");
        long now = System.currentTimeMillis();
        double chance = cfg("virus.spread-chance", 0.08);
        long delay = (long) cfg("virus.perk-delay-seconds", 180) * 1000L;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            String perk = infected.get(p.getUniqueId());
            if (perk == null || p.getGameMode() == GameMode.SPECTATOR) continue;
            p.getWorld().spawnParticle(Particle.SNEEZE, p.getLocation().add(0, 1.8, 0), 1, 0.2, 0.1, 0.2, 0.0);
            if (active) {
                for (Player other : p.getWorld().getPlayers()) {
                    if (other == p || other.getGameMode() == GameMode.SPECTATOR
                            || infected.containsKey(other.getUniqueId())
                            || immune.getOrDefault(other.getUniqueId(), 0L) > now) continue;
                    if (other.getLocation().distanceSquared(p.getLocation()) <= 9 && rnd() < chance) infect(other);
                }
            }
            if (rnd() < 1.0 / 60) symptom(p);
            if (now - since.getOrDefault(p.getUniqueId(), now) >= delay) gift(p, perk);
        }
    }

    // дебаффы: чих, озноб, тахикардия
    private void symptom(Player p) {
        switch (ThreadLocalRandom.current().nextInt(4)) {
            case 0 -> {
                p.sendActionBar(Component.text("Вы закашляли...", NamedTextColor.DARK_GREEN));
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_BREATH, 1f, 0.6f);
                effect(p, PotionEffectType.NAUSEA, 100);
            }
            case 1 -> {
                p.sendActionBar(Component.text("Вас бросило в озноб", NamedTextColor.AQUA));
                effect(p, PotionEffectType.SLOWNESS, 100);
            }
            case 2 -> {
                p.sendActionBar(Component.text("Сердце колотится", NamedTextColor.RED));
                p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 1f);
                effect(p, PotionEffectType.WEAKNESS, 200);
            }
            default -> {
                p.sendActionBar(Component.text("Вы чихнули", NamedTextColor.GREEN));
                p.playSound(p.getLocation(), Sound.ENTITY_PANDA_SNEEZE, 1f, 1f);
                effect(p, PotionEffectType.HUNGER, 160);
            }
        }
    }

    // баффы: «Дар» проявляется спустя время после заражения
    private void gift(Player p, String perk) {
        if (announced.add(p.getUniqueId())) {
            String text = switch (perk) {
                case "SPEED" -> "Болезнь проявилась как Дар: вы стали быстрее.";
                case "NIGHT" -> "Болезнь проявилась как Дар: вы видите в темноте.";
                case "JUMP" -> "Болезнь проявилась как Дар: вы прыгаете выше.";
                default -> "Болезнь проявилась как Дар: падения больше не ранят.";
            };
            p.sendMessage(Component.text(text, NamedTextColor.DARK_GREEN));
        }
        switch (perk) {
            case "SPEED" -> effect(p, PotionEffectType.SPEED, 80);
            case "NIGHT" -> effect(p, PotionEffectType.NIGHT_VISION, 400);
            case "JUMP" -> effect(p, PotionEffectType.JUMP_BOOST, 80);
            default -> { } // падения гасит onFall
        }
    }

    private void infect(Player p) {
        UUID id = p.getUniqueId();
        if (infected.containsKey(id)) return;
        String perk = PERKS[ThreadLocalRandom.current().nextInt(PERKS.length)];
        long now = System.currentTimeMillis();
        infected.put(id, perk);
        since.put(id, now);
        data.set("virus.infected." + id, perk);
        data.set("virus.since." + id, now);
        save();
        p.sendActionBar(Component.text("Вам нездоровится...", NamedTextColor.DARK_GREEN));
    }

    private void cure(UUID id) {
        if (infected.remove(id) == null) return;
        since.remove(id);
        announced.remove(id);
        data.set("virus.infected." + id, null);
        data.set("virus.since." + id, null);
        immune.put(id, System.currentTimeMillis() + 600_000L);
        save();
        Player p = plugin.getServer().getPlayer(id);
        if (p != null) {
            p.removePotionEffect(PotionEffectType.SPEED);
            p.removePotionEffect(PotionEffectType.NIGHT_VISION);
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            p.sendMessage(Component.text("Вы чувствуете себя здоровым.", NamedTextColor.GREEN));
        }
    }

    private void cureAll() {
        for (UUID id : new ArrayList<>(infected.keySet())) cure(id);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player p
                && "FALL".equals(infected.get(p.getUniqueId()))
                && System.currentTimeMillis() - since.getOrDefault(p.getUniqueId(), 0L)
                >= (long) cfg("virus.perk-delay-seconds", 180) * 1000L) {
            e.setCancelled(true);
        }
    }

    // заражённый зомби может передать вирус
    @EventHandler(ignoreCancelled = true)
    public void onZombieHit(EntityDamageByEntityEvent e) {
        if (!data.getBoolean("virus.active") || !(e.getDamager() instanceof Zombie)
                || !(e.getEntity() instanceof Player p) || !alive(p)) return;
        if (immune.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        if (rnd() < cfg("virus.zombie-chance", 0.15)) infect(p);
    }

    // лекарство: по умолчанию зачарованное золотое яблоко
    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        Material cure = Material.matchMaterial(plugin.getConfig().getString("events.virus.cure-item", "ENCHANTED_GOLDEN_APPLE"));
        if (cure != null && e.getItem().getType() == cure) cure(e.getPlayer().getUniqueId());
    }

    // ---------- радиация ----------

    private void radiation() {
        if (!data.getBoolean("radiation.active")) return;
        Location center = data.getLocation("radiation.center");
        if (center == null || center.getWorld() == null) return;
        double radius = data.getDouble("radiation.radius", 40);
        boolean sealed = data.getBoolean("radiation.sealed");
        if (!sealed) {
            center.getWorld().spawnParticle(Particle.LARGE_SMOKE, center.clone().add(0, 1, 0), 15,
                    radius / 4, 1.5, radius / 4, 0.01);
        }
        if (sealed) return;
        double damage = cfg("radiation.damage", 1.0);
        for (Player p : center.getWorld().getPlayers()) {
            if (!alive(p)) continue;
            double dist = Math.hypot(p.getX() - center.getX(), p.getZ() - center.getZ());
            if (dist > radius) continue;
            p.sendActionBar(Component.text("Радиация! Покиньте зону.", NamedTextColor.DARK_RED));
            p.playSound(p.getLocation(), Sound.BLOCK_COMPARATOR_CLICK, 0.6f, (float) (0.6 + 1.4 * (1 - dist / radius)));
            effect(p, PotionEffectType.HUNGER, 100);
            p.damage(damage);
        }
    }

    // ---------- снежная буря ----------

    private boolean isLit(Block b) {
        return b.getBlockData() instanceof Lightable l && l.isLit();
    }

    private boolean exposed(Player p) {
        return p.getEyeLocation().getBlockY() > p.getWorld().getHighestBlockYAt(p.getLocation(), HeightMap.MOTION_BLOCKING);
    }

    private boolean nearHeat(Player p) {
        Block base = p.getLocation().getBlock();
        for (int x = -3; x <= 3; x++)
            for (int y = -2; y <= 3; y++)
                for (int z = -3; z <= 3; z++) {
                    Block b = base.getRelative(x, y, z);
                    Material t = b.getType();
                    if (t == Material.FIRE || t == Material.SOUL_FIRE || t == Material.LAVA) return true;
                    if ((t == Material.CAMPFIRE || t == Material.SOUL_CAMPFIRE || t == Material.FURNACE
                            || t == Material.BLAST_FURNACE || t == Material.SMOKER) && isLit(b)) return true;
                }
        return false;
    }

    private double distance(Player p) {
        Location spawn = world().getSpawnLocation();
        return Math.hypot(p.getX() - spawn.getX(), p.getZ() - spawn.getZ());
    }

    // глубина в буре: -1 = фронт ещё не дошёл, 0 = у самой стены, 1 = глубоко внутри
    private double depth(Player p, double front) {
        double dist = distance(p);
        if (dist < front) return -1;
        double range = Math.max(50, cfg("blizzard.depth-range", 300));
        return Math.min(1.0, (dist - front) / range);
    }

    // сила снегопада 0..1: лёгкий снег везде, перед стеной гуще, в буре ещё гуще
    private double snowLevel(Player p, double front) {
        double d = depth(p, front);
        if (d >= 0) return 0.5 + 0.5 * d;
        double gap = front - distance(p);
        return 0.12 + 0.38 * Math.max(0, 1 - gap / 200);
    }

    // снег как настоящая погода (в паке дождь нарисован снегом); в самой буре сверху сыплется ещё больше
    private void snow() {
        if (!data.getBoolean("blizzard.active")) return;
        double front = data.getDouble("blizzard.front", 0);
        boolean extra = plugin.getConfig().getBoolean("events.blizzard.extra-particles", true);
        for (Player p : world().getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            if (snowing.add(p.getUniqueId())) p.setPlayerWeather(WeatherType.DOWNFALL);
            double f = depth(p, front);
            if (!extra || f < 0 || !exposed(p)) continue;
            Location at = p.getEyeLocation().add(0, 2, 0);
            p.spawnParticle(Particle.SNOWFLAKE, at, (int) (40 + 200 * f), 6, 4, 6, 0.2 + 0.4 * f);
            p.spawnParticle(Particle.WHITE_ASH, at, (int) (30 + 120 * f), 5, 3, 5, 0.1);
        }
    }

    // для термометра
    boolean blizzardActive() {
        return data.getBoolean("blizzard.active");
    }

    double stormDepth(Player p) {
        return blizzardActive() ? depth(p, data.getDouble("blizzard.front", 0)) : -1;
    }

    boolean isExposed(Player p) {
        return exposed(p);
    }

    boolean isNearHeat(Player p) {
        return nearHeat(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        snowing.remove(e.getPlayer().getUniqueId());
    }

    private void blizzard() {
        if (!data.getBoolean("blizzard.active")) return;
        World w = world();

        // фронт идёт к спавну всё медленнее
        double front = data.getDouble("blizzard.front", 0);
        if (front > 0) {
            double start = Math.max(1, data.getDouble("blizzard.start", front));
            double slow = 0.15 + 0.85 * Math.min(1, front / start);
            front = Math.max(0, front - data.getDouble("blizzard.speed", 30) / 30.0 * slow);
            data.set("blizzard.front", front);
            int step = (int) (front / 100);
            if (front > 0 && step < lastAnnounce) {
                lastAnnounce = step;
                plugin.getServer().broadcast(Component.text("Снежная буря в " + (int) front + " блоках от спавна.", NamedTextColor.AQUA));
            }
            if (front == 0 && !data.getBoolean("blizzard.arrived")) {
                data.set("blizzard.arrived", true);
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    p.showTitle(Title.title(Component.empty(), Component.text("Буря накрыла спавн", NamedTextColor.AQUA)));
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.6f);
                }
            }
        }

        Location gen = data.getLocation("blizzard.generator");
        double genRadius = data.getDouble("blizzard.gen-radius", 12);
        boolean genLit = gen != null && gen.getWorld() == w && isLit(gen.getBlock());
        double damageMax = cfg("blizzard.damage-max", 3.0);
        for (Player p : w.getPlayers()) {
            if (!alive(p)) continue;
            double f = depth(p, front);
            if (f < 0) continue; // фронт ещё не дошёл
            if (genLit && p.getLocation().distance(gen) <= genRadius) {
                p.setFreezeTicks(0); // рядом с работающим генератором тепло
                continue;
            }
            if (!exposed(p) || nearHeat(p)) continue;
            p.setFreezeTicks(Math.min(p.getMaxFreezeTicks(), p.getFreezeTicks() + 60));
            // чем глубже, тем хуже видно, медленнее идти и больнее
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, f > 0.85 ? 2 : f > 0.5 ? 1 : 0, false, false));
            if (f > 0.1) effect(p, PotionEffectType.DARKNESS, 100);
            if (f > 0.3) effect(p, PotionEffectType.BLINDNESS, 60); // дальше почти ничего не видно
            p.damage(0.5 + (damageMax - 0.5) * f);
            p.sendActionBar(Component.text("Вас накрыла буря. Найдите тепло!", NamedTextColor.AQUA));
        }
    }

    // ---------- запуск и остановка ----------

    boolean isActive(String kind) {
        return switch (kind) {
            case "barrier" -> barrierActive();
            case "virus" -> data.getBoolean("virus.active");
            case "radiation" -> data.getBoolean("radiation.active");
            case "blizzard" -> data.getBoolean("blizzard.active");
            default -> false;
        };
    }

    List<String> describe(String kind) {
        List<String> lines = new ArrayList<>();
        switch (kind) {
            case "barrier" -> {
                if (!barrierActive()) {
                    lines.add("Выключен");
                } else {
                    lines.add("Радиус: " + (int) (world().getWorldBorder().getSize() / 2) + " блоков от спавна");
                    double target = data.getDouble("barrier.target", 0);
                    if (target > 0) {
                        lines.add("Расширяется до " + (int) target + " (+" + data.getDouble("barrier.per-minute", 5) + "/мин)");
                    }
                }
            }
            case "virus" -> {
                lines.add(data.getBoolean("virus.active") ? "Идёт, вирус распространяется" : "Выключен");
                lines.add("Заражено: " + infected.size());
            }
            case "radiation" -> {
                if (!data.getBoolean("radiation.active")) {
                    lines.add("Выключена");
                } else {
                    Location c = data.getLocation("radiation.center");
                    lines.add("Радиус: " + (int) data.getDouble("radiation.radius", 40)
                            + (c == null ? "" : ", центр " + c.getBlockX() + " " + c.getBlockZ()));
                    lines.add(data.getBoolean("radiation.sealed") ? "Закрыта саркофагом" : "Опасна");
                }
            }
            case "blizzard" -> {
                if (!data.getBoolean("blizzard.active")) {
                    lines.add("Выключена");
                } else {
                    double front = data.getDouble("blizzard.front", 0);
                    lines.add(front > 0 ? "Фронт в " + (int) front + " блоках от спавна" : "Буря накрыла спавн");
                    Location gen = data.getLocation("blizzard.generator");
                    lines.add(gen == null ? "Генератор не задан"
                            : "Генератор: " + (gen.getWorld() == world() && isLit(gen.getBlock()) ? "греет" : "не горит"));
                }
            }
            default -> { }
        }
        return lines;
    }

    // быстрый запуск и остановка из /admin (параметры берутся из config.yml)
    String toggle(String kind, Player admin) {
        if (isActive(kind)) {
            stop(kind);
            return "Событие остановлено.";
        }
        switch (kind) {
            case "barrier" -> barrierOn((int) cfg("barrier.radius", 1000));
            case "virus" -> {
                List<Player> others = new ArrayList<>(plugin.getServer().getOnlinePlayers());
                others.remove(admin);
                if (others.isEmpty()) return "Нужен хотя бы один другой игрок онлайн: он станет нулевым пациентом.";
                virusStart(others.get(ThreadLocalRandom.current().nextInt(others.size())));
            }
            case "radiation" -> radiationStart(admin.getLocation(), (int) cfg("radiation.radius", 40));
            case "blizzard" -> blizzardStart(cfg("blizzard.start-radius", 1500), cfg("blizzard.speed-per-minute", 30));
            default -> { return "Неизвестное событие."; }
        }
        return "Событие запущено.";
    }

    private void stop(String kind) {
        switch (kind) {
            case "barrier" -> barrierOff();
            case "virus" -> {
                data.set("virus.active", false);
                cureAll();
                save();
            }
            case "radiation" -> {
                data.set("radiation.active", false);
                data.set("radiation.sealed", false);
                data.set("radiation.center", null);
                save();
            }
            case "blizzard" -> {
                data.set("blizzard.active", false);
                data.set("blizzard.arrived", false);
                data.set("blizzard.front", 0);
                lastAnnounce = Integer.MAX_VALUE;
                world().setStorm(false);
                world().setThundering(false);
                snowing.clear();
                for (Player p : plugin.getServer().getOnlinePlayers()) p.resetPlayerWeather();
                save();
            }
            default -> { }
        }
    }

    private void virusStart(Player patientZero) {
        data.set("virus.active", true);
        infect(patientZero);
        save();
    }

    private void radiationStart(Location center, int radius) {
        data.set("radiation.active", true);
        data.set("radiation.sealed", false);
        data.set("radiation.center", center);
        data.set("radiation.radius", radius);
        save();
        plugin.getServer().broadcast(Component.text("Вдалеке прогремел взрыв. Над землёй поднимается дым.", NamedTextColor.GRAY));
        center.getWorld().strikeLightningEffect(center);
    }

    private void blizzardStart(double startRadius, double speed) {
        data.set("blizzard.active", true);
        data.set("blizzard.arrived", false);
        data.set("blizzard.front", startRadius);
        data.set("blizzard.start", startRadius);
        data.set("blizzard.speed", speed);
        lastAnnounce = Integer.MAX_VALUE;
        save();
        plugin.getServer().broadcast(Component.text("Вода начинает замерзать. Со стороны края мира идёт снежная буря.", NamedTextColor.AQUA));
    }

    // ---------- команда /mevent ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            for (String kind : KINDS) {
                sender.sendMessage(kind + ": " + String.join("; ", describe(kind)));
            }
            return true;
        }
        String kind = args[0].toLowerCase(Locale.ROOT);
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        if (!List.of(KINDS).contains(kind)) return false;
        if (sub.equals("status")) {
            sender.sendMessage(kind + ": " + String.join("; ", describe(kind)));
            return true;
        }
        switch (kind) {
            case "barrier" -> {
                return barrierCommand(sender, sub, args);
            }
            case "virus" -> {
                return virusCommand(sender, sub, args);
            }
            case "radiation" -> {
                return radiationCommand(sender, sub, args);
            }
            default -> {
                return blizzardCommand(sender, sub, args);
            }
        }
    }

    private static Integer integer(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double number(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // /mevent barrier on <радиус> | expand <радиус> <блоков/мин> | off
    private boolean barrierCommand(CommandSender sender, String sub, String[] args) {
        switch (sub) {
            case "on" -> {
                Integer radius = args.length > 2 ? integer(args[2]) : (Integer) (int) cfg("barrier.radius", 1000);
                if (radius == null || radius < 100) {
                    sender.sendMessage("Минимальный радиус 100");
                    return true;
                }
                barrierOn(radius);
                sender.sendMessage("Барьер: " + radius + " блоков от спавна");
            }
            case "expand" -> {
                if (!barrierActive()) {
                    sender.sendMessage("Сначала включите барьер: /mevent barrier on <радиус>");
                    return true;
                }
                Integer target = args.length > 2 ? integer(args[2]) : (Integer) (int) cfg("barrier.expand-target", 5000);
                Double perMinute = args.length > 3 ? number(args[3]) : (Double) cfg("barrier.expand-per-minute", 5);
                if (target == null || perMinute == null || perMinute <= 0) return false;
                data.set("barrier.target", target);
                data.set("barrier.per-minute", perMinute);
                save();
                sender.sendMessage("Барьер расширяется до " + target + " по " + perMinute + " блоков в минуту");
            }
            case "off" -> {
                barrierOff();
                sender.sendMessage("Барьер снят");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // /mevent virus start [ник] | cure <ник|all> | stop
    private boolean virusCommand(CommandSender sender, String sub, String[] args) {
        switch (sub) {
            case "start" -> {
                Player target = args.length > 2 ? plugin.getServer().getPlayerExact(args[2]) : null;
                if (target == null && args.length <= 2) {
                    List<Player> all = new ArrayList<>(plugin.getServer().getOnlinePlayers());
                    all.removeIf(p -> p == sender);
                    if (!all.isEmpty()) target = all.get(ThreadLocalRandom.current().nextInt(all.size()));
                }
                if (target == null) {
                    sender.sendMessage("Укажите ник игрока, который сейчас на сервере");
                    return true;
                }
                virusStart(target);
                sender.sendMessage("Вирус запущен, нулевой пациент: " + target.getName());
            }
            case "cure" -> {
                if (args.length < 3) return false;
                if (args[2].equalsIgnoreCase("all")) {
                    cureAll();
                    sender.sendMessage("Вылечены все");
                } else {
                    Player target = plugin.getServer().getPlayerExact(args[2]);
                    if (target == null) {
                        sender.sendMessage("Игрок не найден");
                        return true;
                    }
                    cure(target.getUniqueId());
                    sender.sendMessage("Вылечен: " + target.getName());
                }
            }
            case "stop" -> {
                stop("virus");
                sender.sendMessage("Вирус остановлен, все вылечены");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // /mevent radiation start [радиус] | seal | unseal | stop
    private boolean radiationCommand(CommandSender sender, String sub, String[] args) {
        switch (sub) {
            case "start" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Команду нужно выполнять в игре: центр радиации там, где вы стоите");
                    return true;
                }
                Integer radius = args.length > 2 ? integer(args[2]) : (Integer) (int) cfg("radiation.radius", 40);
                if (radius == null || radius < 5) {
                    sender.sendMessage("Минимальный радиус 5");
                    return true;
                }
                radiationStart(p.getLocation(), radius);
                sender.sendMessage("Радиация запущена, радиус " + radius);
            }
            case "seal" -> {
                if (!data.getBoolean("radiation.active")) {
                    sender.sendMessage("Радиация не запущена");
                    return true;
                }
                data.set("radiation.sealed", true);
                save();
                sender.sendMessage("Кратер закрыт саркофагом, радиация больше не действует");
            }
            case "unseal" -> {
                data.set("radiation.sealed", false);
                save();
                sender.sendMessage("Саркофаг разрушен, радиация снова опасна");
            }
            case "stop" -> {
                stop("radiation");
                sender.sendMessage("Радиация остановлена");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // /mevent blizzard start [радиус старта] [блоков/мин] | stop | generator [радиус]
    private boolean blizzardCommand(CommandSender sender, String sub, String[] args) {
        switch (sub) {
            case "start" -> {
                Double start = args.length > 2 ? number(args[2]) : (Double) cfg("blizzard.start-radius", 1500);
                Double speed = args.length > 3 ? number(args[3]) : (Double) cfg("blizzard.speed-per-minute", 30);
                if (start == null || speed == null || start < 0 || speed <= 0) return false;
                blizzardStart(start, speed);
                sender.sendMessage("Буря запущена: фронт " + start.intValue() + " блоков, скорость " + speed + " блоков в минуту");
            }
            case "stop" -> {
                stop("blizzard");
                sender.sendMessage("Буря остановлена");
            }
            case "generator" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Команду нужно выполнять в игре: посмотрите на печь или костёр");
                    return true;
                }
                Block target = p.getTargetBlockExact(6);
                if (target == null || !(target.getBlockData() instanceof Lightable)) {
                    sender.sendMessage("Посмотрите на печь, костёр или другой блок, который горит");
                    return true;
                }
                Integer radius = args.length > 2 ? integer(args[2]) : (Integer) (int) cfg("blizzard.generator-radius", 12);
                if (radius == null || radius < 2) return false;
                data.set("blizzard.generator", target.getLocation());
                data.set("blizzard.gen-radius", radius);
                save();
                sender.sendMessage("Тепловой генератор задан, тепло в радиусе " + radius + " блоков, пока блок горит");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return filter(List.of("status", "barrier", "virus", "radiation", "blizzard"), args[0]);
        if (args.length == 2) {
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "barrier" -> filter(List.of("on", "expand", "off", "status"), args[1]);
                case "virus" -> filter(List.of("start", "cure", "stop", "status"), args[1]);
                case "radiation" -> filter(List.of("start", "seal", "unseal", "stop", "status"), args[1]);
                case "blizzard" -> filter(List.of("start", "stop", "generator", "status"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("virus")
                && (args[1].equalsIgnoreCase("start") || args[1].equalsIgnoreCase("cure"))) {
            List<String> names = new ArrayList<>();
            if (args[1].equalsIgnoreCase("cure")) names.add("all");
            for (Player p : plugin.getServer().getOnlinePlayers()) names.add(p.getName());
            return filter(names, args[2]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String low = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(low)).toList();
    }
}
