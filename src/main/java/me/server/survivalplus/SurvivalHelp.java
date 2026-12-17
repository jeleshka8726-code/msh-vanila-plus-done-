package me.server.survivalplus;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.*;
import java.util.*;
final class SurvivalHelp implements CommandExecutor {
 public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
  if (a.length>0 && a[0].equalsIgnoreCase("help") && a.length>1 && a[1].equalsIgnoreCase("events")) {
   s.sendMessage(Component.text("SurvivalPlus • События и сюжет", NamedTextColor.GOLD));
   s.sendMessage(Component.text("/mevent — запуск события (администратор)", NamedTextColor.YELLOW));
   s.sendMessage(Component.text("/mlore — управление сюжетной линией (администратор)", NamedTextColor.YELLOW));
   s.sendMessage(Component.text("События — игровые встречи и сюжетные активности SurvivalPlus.", NamedTextColor.GRAY));
   return true;
  }
  s.sendMessage(Component.text("SurvivalPlus • Справка", NamedTextColor.GOLD));
  s.sendMessage(Component.text("Игрокам: /menu, /rtp, /sit, /daily, /r <текст>, /chestlog", NamedTextColor.GREEN));
  s.sendMessage(Component.text("Сюжет и события: /survival help events", NamedTextColor.YELLOW));
  if (s.hasPermission("survivalplus.admin")) {
   s.sendMessage(Component.text("Администратору: /mevent, /mgive, /mlore, /mborder, /rname", NamedTextColor.RED));
  }
  s.sendMessage(Component.text("Описание команд: /help <команда>", NamedTextColor.GRAY));
  return true;
 }
}
