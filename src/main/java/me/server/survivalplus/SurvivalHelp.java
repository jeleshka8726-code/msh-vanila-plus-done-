package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

final class SurvivalHelp implements CommandExecutor {
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("help") && args.length > 1
                && args[1].equalsIgnoreCase("events")) {
            sender.sendMessage(Component.text("SurvivalPlus — события и сюжет", NamedTextColor.GOLD));
            sender.sendMessage(Component.text("/mevent <1-30|random> [ник] — запустить сюжетное событие (админ).", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mlore start|status|reset — управление сюжетом (админ).", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mlore letter <ник> — отправить письмо игроку (админ).", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mlore tp <1-5> <ник> — переместить игрока к сюжетной точке (админ).", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("События раскрывают историю мира и запускают связанные игровые сцены.", NamedTextColor.GRAY));
            return true;
        }
        sender.sendMessage(Component.text("SurvivalPlus — доступные команды", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("/menu — главное меню", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/rtp — меню случайной телепортации", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/sit — сесть", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/daily — ежедневная награда", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/chestlog — управление историей сундуков; анализатор ПКМ по сундуку", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/r <текст> — сообщение по радио", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/survival help events — команды событий и сюжет", NamedTextColor.YELLOW));
        if (sender.hasPermission("survivalplus.admin")) {
            sender.sendMessage(Component.text("Администратору: /mevent, /mgive, /mlore, /mborder", NamedTextColor.RED));
        }
        return true;
    }
}
