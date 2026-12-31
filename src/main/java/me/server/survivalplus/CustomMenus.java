package me.server.survivalplus;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import java.util.*;

final class CustomMenus implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final Lore lore;
    private final Events events;
    private final Map<UUID,String> pendingInput = new java.util.concurrent.ConcurrentHashMap<>();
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
    CustomMenus(SurvivalPlus plugin,Lore lore,Events events){this.plugin=plugin;this.lore=lore;this.events=events;}
    private String path(Player p,String setting){return "players."+p.getUniqueId()+"."+setting;}
    private NamedTextColor getColor(Player p,String setting){
        String value=plugin.getConfig().getString(path(p,setting),"WHITE");
        for(NamedTextColor c:COLORS) if(c.toString().equalsIgnoreCase(value)) return c;
        return NamedTextColor.WHITE;
    }
    private ItemStack button(Material material,String name,String... loreLines){
        ItemStack item=new ItemStack(material);
        item.editMeta(meta->{
            meta.displayName(Component.text(name,NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC,false));
            meta.lore(Arrays.stream(loreLines).map(s->Component.text(s,NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC,false)).toList());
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
            openAdmin(p); return true;
        }
        openCustom(p); return true;
    }
    private void openCustom(Player p){
        Menu m=open(p,"custom",0,"Настройки персонажа",27);
        m.inventory.setItem(10,button(Material.NAME_TAG,"Цвет ника","Сейчас: "+getColor(p,"name-color")));
        m.inventory.setItem(12,button(Material.WRITABLE_BOOK,"Цвет сообщений","Выбрать цвет текста в чате"));
        m.inventory.setItem(14,button(Material.ENDER_EYE,"Измерение в TAB",
                plugin.getConfig().getBoolean(path(p,"show-dimension"),true)?"Сейчас: показывается":"Сейчас: скрыто"));
        m.inventory.setItem(16,button(Material.GLOW_INK_SAC,"Стиль ника","Жирный, курсив, подчёркивание, зачёркивание","HEX-цвет и градиент"));
    }
    private void openColors(Player p,String setting){
        Menu m=open(p,"color:"+setting,0,"Выбери цвет",27);
        for(int i=0;i<COLORS.length;i++) m.inventory.setItem(9+i,button(DYES[i],COLORS[i].toString(),"Нажми, чтобы выбрать"));
    }
    private boolean decoration(Player p,String key){return plugin.getConfig().getBoolean(path(p,"name-"+key),false);}
    private void toggleDecoration(Player p,String key){
        String k=path(p,"name-"+key);plugin.getConfig().set(k,!plugin.getConfig().getBoolean(k,false));plugin.saveConfig();
    }
    private void openNameStyle(Player p){
        Menu m=open(p,"name-style",0,"Оформление ника",27);
        String[] keys={"bold","italic","underlined","strikethrough","obfuscated"};
        String[] labels={"Жирный","Курсив","Подчёркнутый","Зачёркнутый","Искажённый"};
        Material[] icons={Material.GOLD_INGOT,Material.FEATHER,Material.PAPER,Material.SHEARS,Material.ENDER_EYE};
        for(int i=0;i<keys.length;i++) m.inventory.setItem(10+i,button(icons[i],labels[i],
                decoration(p,keys[i])?"Включено":"Выключено","Нажми, чтобы переключить"));
        m.inventory.setItem(16,button(Material.POTION,"HEX-цвет ника",
                "Текущий: "+plugin.getConfig().getString(path(p,"name-hex"),"не задан"),
                "Нажми и отправь в чат #RRGGBB"));
        m.inventory.setItem(20,button(Material.FIREWORK_STAR,"Градиент ника",
                "Текущий: "+plugin.getConfig().getString(path(p,"name-gradient"),"не задан"),
                "Нажми и отправь два HEX-кода: #FF0000 #00AAFF"));
        m.inventory.setItem(22,button(Material.BARRIER,"Сбросить оформление","Отключить эффекты, HEX и градиент"));
    }
    private void openAdmin(Player p){
        Menu m=open(p,"admin-root",0,"Админ-меню",27);
        m.inventory.setItem(11,button(Material.NOTE_BLOCK,"Кастомные предметы","Радио, антенны и светящаяся кисть"));
        m.inventory.setItem(13,button(Material.SNOWBALL,"События МШ3","Барьер, вирус, радиация и снежная буря"));
        m.inventory.setItem(15,button(Material.CHEST,"Обычные предметы","Каталог всех стандартных предметов"));
    }
    private static final String[] EVENT_KINDS={"barrier","virus","radiation","blizzard"};
    private static final int[] EVENT_SLOTS={10,12,14,16};
    private static final Material[] EVENT_ICONS={Material.BARRIER,Material.SPIDER_EYE,Material.GLOWSTONE_DUST,Material.SNOWBALL};
    private static final String[] EVENT_NAMES={"Барьер","Вирус","Радиация","Снежная буря"};
    private void openEvents(Player p){
        Menu m=open(p,"events",0,"События МШ3",27);
        for(int i=0;i<EVENT_KINDS.length;i++){
            List<String> lines=new ArrayList<>(events.describe(EVENT_KINDS[i]));
            lines.add(events.isActive(EVENT_KINDS[i])?"Нажми, чтобы остановить":"Нажми, чтобы запустить");
            lines.add("Настройка: /mevent "+EVENT_KINDS[i]);
            m.inventory.setItem(EVENT_SLOTS[i],button(EVENT_ICONS[i],EVENT_NAMES[i],lines.toArray(new String[0])));
        }
        m.inventory.setItem(22,button(Material.ARROW,"Назад"));
    }
    private void openCustomItems(Player p){
        Menu m=open(p,"custom-items",0,"Кастомные предметы",27);
        ItemStack[] items={lore.radio(),lore.radios().create(2,1),lore.radios().create(3,1),
                lore.radios().antenna(),lore.radios().antenna(2),lore.brush(),Thermometer.create(plugin)};
        String[] names={"Радио I уровня","Радио II уровня","Радио III уровня","Антенна","Железная антенна",
                "Светящаяся кисть","Термометр"};
        for(int i=0;i<items.length;i++){
            String itemName=names[i];
            items[i].editMeta(meta -> meta.displayName(Component.text(itemName,NamedTextColor.GOLD)));
        }
        for(int i=0;i<items.length;i++) m.inventory.setItem(i+9,items[i]);
        m.inventory.setItem(22,button(Material.ARROW,"Назад"));
    }
    private void openItems(Player p,int page){
        List<Material> items=Arrays.stream(Material.values()).filter(m->m.isItem()&&!m.isAir())
                .sorted(Comparator.comparing(Material::name)).toList();
        int maxPage=(items.size()-1)/45, safePage=Math.max(0,Math.min(page,maxPage));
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
            else if(slot==14){String k=path(p,"show-dimension");plugin.getConfig().set(k,!plugin.getConfig().getBoolean(k,true));plugin.saveConfig();openCustom(p);}
            else if(slot==16)openNameStyle(p);
        }else if(m.kind.startsWith("color:")){
            if(slot>=9&&slot<9+COLORS.length){
                plugin.getConfig().set(path(p,m.kind.substring(6)),COLORS[slot-9].toString());
                plugin.saveConfig();p.sendMessage(Component.text("Цвет сохранён.",NamedTextColor.GREEN));openCustom(p);
            }
        }else if(m.kind.equals("name-style")){
            String[] keys={"bold","italic","underlined","strikethrough","obfuscated"};
            if(slot>=10&&slot<15){toggleDecoration(p,keys[slot-10]);openNameStyle(p);}
            else if(slot==16||slot==20){
                String mode=slot==16?"hex":"gradient";pendingInput.put(p.getUniqueId(),mode);
                p.closeInventory();
                p.sendMessage(Component.text(slot==16?"Введите HEX-цвет, например #33AAFF:":"Введите два HEX-цвета через пробел, например #FF0000 #0000FF:",NamedTextColor.YELLOW));
            }else if(slot==22){
                for(String key:List.of("bold","italic","underlined","strikethrough","obfuscated"))plugin.getConfig().set(path(p,"name-"+key),false);
                plugin.getConfig().set(path(p,"name-hex"),null);plugin.getConfig().set(path(p,"name-gradient"),null);
                plugin.saveConfig();openNameStyle(p);
            }
        }else if(m.kind.equals("admin-root")){
            if(slot==11)openCustomItems(p);else if(slot==13)openEvents(p);else if(slot==15)openItems(p,0);
        }else if(m.kind.equals("events")){
            if(slot==22){openAdmin(p);return;}
            for(int i=0;i<EVENT_SLOTS.length;i++){
                if(slot==EVENT_SLOTS[i]){
                    p.sendMessage(Component.text(EVENT_NAMES[i]+": "+events.toggle(EVENT_KINDS[i],p),NamedTextColor.YELLOW));
                    openEvents(p);
                }
            }
        }else if(m.kind.equals("custom-items")){
            if(slot==22){openAdmin(p);return;}
            if(slot>=9&&slot<=17){
                ItemStack reward=m.inventory.getItem(slot);
                if(reward!=null){p.getInventory().addItem(reward.clone()).values().forEach(left->p.getWorld().dropItemNaturally(p.getLocation(),left));
                    p.sendMessage(Component.text("Кастомный предмет выдан.",NamedTextColor.GREEN));}
            }
        }else if(m.kind.equals("items")){
            if(slot==49){p.closeInventory();return;}
            if(slot==45&&m.page>0){openItems(p,m.page-1);return;}
            if(slot==53){openItems(p,m.page+1);return;}
            ItemStack selected=m.inventory.getItem(slot);
            if(selected!=null&&selected.getType().isItem()&&!selected.getType().isAir()){
                ItemStack reward=new ItemStack(selected.getType(),selected.getType().getMaxStackSize());
                p.getInventory().addItem(reward).values().forEach(left->p.getWorld().dropItemNaturally(p.getLocation(),left));
            }
        }
    }
    @EventHandler public void onDrag(InventoryDragEvent e){if(e.getInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @EventHandler public void onChatInput(AsyncChatEvent e){
        Player player=e.getPlayer();
        String mode=pendingInput.remove(player.getUniqueId());
        if(mode==null)return;
        e.setCancelled(true);
        String input=PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        plugin.getServer().getScheduler().runTask(plugin,()->{
            Player p=player;
            if(mode.equals("hex")){
                if(input.matches("(?i)#[0-9a-f]{6}")){
                    plugin.getConfig().set(path(p,"name-hex"),input.toUpperCase(Locale.ROOT));
                    plugin.getConfig().set(path(p,"name-gradient"),null);
                    p.sendMessage(Component.text("HEX-цвет ника сохранён.",NamedTextColor.GREEN));
                }else p.sendMessage(Component.text("Неверный формат. Используй #RRGGBB.",NamedTextColor.RED));
            }else{
                String[] parts=input.split("\\s+");
                if(parts.length==2&&parts[0].matches("(?i)#[0-9a-f]{6}")&&parts[1].matches("(?i)#[0-9a-f]{6}")){
                    plugin.getConfig().set(path(p,"name-gradient"),parts[0].toUpperCase(Locale.ROOT)+" "+parts[1].toUpperCase(Locale.ROOT));
                    plugin.getConfig().set(path(p,"name-hex"),null);
                    p.sendMessage(Component.text("Градиент ника сохранён.",NamedTextColor.GREEN));
                }else p.sendMessage(Component.text("Неверный формат. Пример: #FF0000 #0000FF",NamedTextColor.RED));
            }
            plugin.saveConfig();openNameStyle(p);
        });
    }
    private Component styledName(Player p){
        String name=p.getName();
        String gradient=plugin.getConfig().getString(path(p,"name-gradient"),"");
        Component result;
        if(!gradient.isBlank()){
            String[] colors=gradient.split("\\s+");
            result=gradient(name,TextColor.fromHexString(colors[0]),TextColor.fromHexString(colors[1]));
        }else{
            String hex=plugin.getConfig().getString(path(p,"name-hex"),"");
            TextColor color=hex.matches("(?i)#[0-9a-f]{6}")?TextColor.fromHexString(hex):getColor(p,"name-color");
            result=Component.text(name,color);
        }
        for(TextDecoration d:List.of(TextDecoration.BOLD,TextDecoration.ITALIC,TextDecoration.UNDERLINED,
                TextDecoration.STRIKETHROUGH,TextDecoration.OBFUSCATED)){
            String key=switch(d){case BOLD->"bold";case ITALIC->"italic";case UNDERLINED->"underlined";
                case STRIKETHROUGH->"strikethrough";case OBFUSCATED->"obfuscated";default->"";};
            if(decoration(p,key))result=result.decorate(d);
        }
        return result;
    }
    private Component gradient(String text,TextColor start,TextColor end){
        int[] cps=text.codePoints().toArray();Component out=Component.empty();
        for(int i=0;i<cps.length;i++){
            float t=cps.length<=1?0f:(float)i/(cps.length-1);
            int r=Math.round(start.red()+(end.red()-start.red())*t);
            int g=Math.round(start.green()+(end.green()-start.green())*t);
            int b=Math.round(start.blue()+(end.blue()-start.blue())*t);
            out=out.append(Component.text(new String(Character.toChars(cps[i])),TextColor.color(r,g,b)));
        }
        return out;
    }
    @EventHandler(priority=EventPriority.HIGH) public void onChat(AsyncChatEvent e){
        if(pendingInput.containsKey(e.getPlayer().getUniqueId())) return;
        e.message(e.message().colorIfAbsent(getColor(e.getPlayer(),"chat-color")));
    }
    void applyTabName(Player player,String dimension,NamedTextColor dimensionColor){
        Component name=styledName(player);
        if(!plugin.getConfig().getBoolean(path(player,"show-dimension"),true)){player.playerListName(name);return;}
        player.playerListName(name.append(Component.text(" • ",NamedTextColor.DARK_GRAY))
                .append(Component.text(dimension,dimensionColor)));
    }
}
