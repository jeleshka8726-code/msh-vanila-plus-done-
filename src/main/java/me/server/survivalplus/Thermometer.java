package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// термометр: ПКМ показывает температуру там, где стоишь
final class Thermometer implements Listener {
    private final SurvivalPlus plugin;
    private final Events events;
    private final NamespacedKey key;
    private final Map<UUID, Long> cooldown = new HashMap<>();

    Thermometer(SurvivalPlus plugin, Events events) {
        this.plugin = plugin;
        this.events = events;
        key = new NamespacedKey(plugin, "thermometer");
        ShapedRecipe recipe = new ShapedRecipe(key, create(plugin));
        recipe.shape("G", "R", "I");
        recipe.setIngredient('G', Material.GLASS_PANE);
        recipe.setIngredient('R', Material.REDSTONE);
        recipe.setIngredient('I', Material.IRON_INGOT);
        plugin.getServer().addRecipe(recipe);
    }

    static ItemStack create(SurvivalPlus plugin) {
        ItemStack stack = new ItemStack(Material.IRON_NUGGET);
        stack.editMeta(m -> {
            m.itemName(Component.text("Термометр", NamedTextColor.AQUA));
            m.lore(List.of(Component.text("ПКМ: узнать температуру", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            m.setItemModel(new NamespacedKey("survivalplus", "thermometer"));
            m.getPersistentDataContainer().set(new NamespacedKey(plugin, "thermometer"), PersistentDataType.INTEGER, 1);
        });
        return stack;
    }

    private boolean isThermometer(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(key);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isThermometer(e.getItemInHand())) e.setCancelled(true);
    }

    // температура в градусах: биом, ночь, укрытие, огонь рядом и снежная буря
    double celsius(Player p) {
        Location l = p.getLocation();
        double t = l.getWorld().getTemperature(l.getBlockX(), l.getBlockY(), l.getBlockZ()) * 30 - 10;
        long time = l.getWorld().getTime();
        if (time >= 13000 && time <= 23000) t -= 5;
        boolean open = events.isExposed(p);
        if (!open) t += 6;
        double storm = events.stormDepth(p);
        if (events.blizzardActive()) {
            t -= open ? 12 : 4;                    // холодно везде, пока идёт буря
            if (storm >= 0 && open) t -= 20 + 35 * storm; // в самой буре гораздо холоднее
        }
        if (events.isNearHeat(p)) t += 22;
        return t;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isThermometer(e.getItem())) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (cooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        cooldown.put(p.getUniqueId(), now + 800);
        double c = celsius(p);
        NamedTextColor color;
        String state;
        if (c >= 15) { color = NamedTextColor.GREEN; state = "тепло"; }
        else if (c >= 0) { color = NamedTextColor.YELLOW; state = "прохладно"; }
        else if (c >= -15) { color = NamedTextColor.AQUA; state = "холодно"; }
        else if (c >= -35) { color = NamedTextColor.BLUE; state = "опасный холод"; }
        else { color = NamedTextColor.DARK_RED; state = "смертельный холод"; }
        Component text = Component.text("Температура: " + Math.round(c) + "°C — " + state, color);
        double storm = events.stormDepth(p);
        if (storm >= 0 && events.isExposed(p)) {
            text = text.append(Component.text("  Буря " + Math.round(storm * 100) + "%", NamedTextColor.WHITE));
        }
        p.sendActionBar(text);
    }
}
