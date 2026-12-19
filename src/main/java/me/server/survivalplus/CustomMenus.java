package me.server.survivalplus;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import java.util.*;

final class CustomMenus implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private static final NamedTextColor[] COLORS = {NamedTextColor.WHITE, NamedTextColor.RED, NamedTextColor.GOLD,
            NamedTextColor.YELLOW, NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.BLUE,
            NamedTextColor.LIGHT_PURPLE, NamedTextColor.DARK_PURPLE, NamedTextColor.GRAY};
    private static final Material[] DYES = {Material.WHITE_WOOL,Material.RED_WOOL,Material.ORANGE_WOOL,
            Material.YELLOW_WOOL,Material.LIME_WOOL,Material.LIGHT_BLUE_WOOL,Material.BLUE_WOOL,
            Material.PINK_WOOL,Material.PURPLE_WOOL,Material.GRAY_WOOL};
    private static final class Menu implements InventoryHolder {
        final String kind; final int page; Inventory inventory;
        Menu(String kind,int page){this.kind=kind;this.page=page;}
        public Inventory getInventory(){return inventory;}
    }
    CustomMenus(SurvivalPlus plugin){this.plugin=plugin;}
    private String path(Player p,String setting){return "players."+p.getUniqueId()+"."+setting;}
    private NamedTextColor getColor(Player p,String setting){
        String value=plugin.getConfig().getString(path(p,setting),"WHITE");
        for(NamedTextColor c:COLORS) if(c.toString().equalsIgnoreCase(value)) return c;
        return NamedTextColor.WHITE;
    }
    private ItemStack button(Material material,String name,String... lore){
        ItemStack item=new ItemStack(material);
        item.editMeta(meta->{
            meta.displayName(Component.text(name,NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC,false));
            meta.lore(Arrays.stream(lore).map(s->Component.text(s,NamedTextColor.GRAY).decoration(TextDecoration.ITALIC,false)).toList());
        });
        return item;
    }
    private Menu open(Player p,String kind,int page,String title,int size){
        Menu menu=new Menu(kind,page);
        menu.inventory=plugin.getServer().createInventory(menu,size,Component.text(title,NamedTextColor.DARK_AQUA));
        p.openInventory(menu.inventory); return menu;
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)) return true;
        if(command.getName().equalsIgnoreCase("admin")){
            if(!p.hasPermission("survivalplus.admin")){p.sendMessage(Component.text("Недостаточно прав.",NamedTextColor.RED));return true;}
            openItems(p,0); return true;
        }
        openCustom(p); return true;
    }
    private void openCustom(Player p){
        Menu m=open(p,"custom",0,"Настройки персонажа",27);
        m.inventory.setItem(10,button(Material.NAME_TAG,"Цвет ника","Сейчас: "+getColor(p,"name-color")));
        m.inventory.setItem(12,button(Material.WRITABLE_BOOK,"Цвет сообщений","Выбрать цвет текста в чате"));
        m.inventory.setItem(14,button(Material.ENDER_EYE,"Измерение в TAB",
                plugin.getConfig().getBoolean(path(p,"show-dimension"),true)?"Сейчас: показывается":"Сейчас: скрыто"));
    }
    private void openColors(Player p,String setting){
        Menu m=open(p,"color:"+setting,0,"Выбери цвет",27);
        for(int i=0;i<COLORS.length;i++) m.inventory.setItem(9+i,button(DYES[i],COLORS[i].toString(),"Нажми, чтобы выбрать"));
    }
    private void openItems(Player p,int page){
        List<Material> items=Arrays.stream(Material.values()).filter(m->m.isItem()&&!m.isAir())
                .sorted(Comparator.comparing(Material::name)).toList();
        int maxPage=(items.size()-1)/45;
        int safePage=Math.max(0,Math.min(page,maxPage));
        Menu m=open(p,"items",safePage,"Админ: предметы "+(safePage+1)+"/"+(maxPage+1),54);
        int start=safePage*45;
        for(int i=0;i<45&&start+i<items.size();i++){
            Material material=items.get(start+i);
            m.inventory.setItem(i,button(material,material.name().toLowerCase(Locale.ROOT).replace('_',' '),"Нажми — получить 1 стак"));
        }
        if(safePage>0)m.inventory.setItem(45,button(Material.ARROW,"Назад"));
        m.inventory.setItem(49,button(Material.BARRIER,"Закрыть"));
        if(safePage<maxPage)m.inventory.setItem(53,button(Material.ARROW,"Вперёд"));
    }
    @EventHandler public void onClick(InventoryClickEvent e){
        if(!(e.getInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||e.getClickedInventory()!=e.getInventory())return;
        int slot=e.getSlot();
        if(m.kind.equals("custom")){
            if(slot==10)openColors(p,"name-color");
            else if(slot==12)openColors(p,"chat-color");
            else if(slot==14){
                String k=path(p,"show-dimension");
                plugin.getConfig().set(k,!plugin.getConfig().getBoolean(k,true));plugin.saveConfig();openCustom(p);
            }
        }else if(m.kind.startsWith("color:")){
            if(slot>=9&&slot<9+COLORS.length){
                plugin.getConfig().set(path(p,m.kind.substring(6)),COLORS[slot-9].toString());
                plugin.saveConfig();p.sendMessage(Component.text("Цвет сохранён.",NamedTextColor.GREEN));openCustom(p);
            }
        }else if(m.kind.equals("items")){
            if(slot==49){p.closeInventory();return;}
            if(slot==45&&m.page>0){openItems(p,m.page-1);return;}
            if(slot==53){openItems(p,m.page+1);return;}
            ItemStack selected=m.inventory.getItem(slot);
            if(selected!=null&&selected.getType().isItem()&&!selected.getType().isAir()){
                ItemStack reward=new ItemStack(selected.getType(),selected.getType().getMaxStackSize());
                p.getInventory().addItem(reward).values().forEach(left->p.getWorld().dropItemNaturally(p.getLocation(),left));
                p.sendMessage(Component.text("Выдано: "+selected.getType(),NamedTextColor.GREEN));
            }
        }
    }
    @EventHandler public void onDrag(InventoryDragEvent e){if(e.getInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    void applyTabName(Player player, String dimension, NamedTextColor dimensionColor) {
        Component name = Component.text(player.getName(), getColor(player, "name-color"));
        if (!plugin.getConfig().getBoolean(path(player, "show-dimension"), true)) {
            player.playerListName(name);
            return;
        }
        Component tabName = name.append(Component.text(" • ", NamedTextColor.DARK_GRAY))
                .append(Component.text(dimension, dimensionColor));
        player.playerListName(tabName);
    }

    @EventHandler(priority=EventPriority.HIGH) public void onChat(AsyncChatEvent e){
        e.message(e.message().colorIfAbsent(getColor(e.getPlayer(),"chat-color")));
    }
}
