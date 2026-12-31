package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

final class SurvivalHelp implements CommandExecutor {
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("help") && args.length > 1
                && args[1].equalsIgnoreCase("events")) {
            sender.sendMessage(Component.text("SurvivalPlus — события как в МШ3", NamedTextColor.GOLD));
            sender.sendMessage(Component.text("/mevent — состояние всех событий (админ).", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mevent barrier on <радиус> | expand <радиус> <блоков/мин> | off", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mevent virus start [ник] | cure <ник|all> | stop", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mevent radiation start [радиус] | seal | unseal | stop", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("/mevent blizzard start [радиус] [блоков/мин] | generator [радиус] | stop", NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("Быстрый запуск и остановка: /admin → События МШ3.", NamedTextColor.GRAY));
            return true;
        }
        sender.sendMessage(Component.text("SurvivalPlus — доступные команды", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("/menu — главное меню", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/rtp — меню случайной телепортации", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/sit — сесть", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/daily — ежедневная награда", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/chestlog — управление историей сундуков; анализатор ПКМ по сундуку", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/r <текст> — сообщение по радио", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/survival help events — команды событий", NamedTextColor.YELLOW));
        if (sender.hasPermission("survivalplus.admin")) {
            sender.sendMessage(Component.text("Администратору: /admin, /mevent, /mgive", NamedTextColor.RED));
        }
        return true;
    }
}
