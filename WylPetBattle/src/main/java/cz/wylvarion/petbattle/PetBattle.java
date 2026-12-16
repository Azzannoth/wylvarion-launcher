package cz.wylvarion.petbattle;

import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.time.LocalDate;
import java.util.*;

/**
 * WylPetBattle 2 – tahové souboje petů ve stylu WoW pet battles.
 * Rodiny s výhodami typů a pasivkami, plemena, 4 schopnosti s cooldowny, aréna s diváky, trénink proti počítači.
 */
public final class PetBattle extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    static final String P = "§8[§d⚔ Pet Battle§8] §7";
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.legacySection();

    private final Map<UUID, UUID> requests = new HashMap<>();
    private final Map<UUID, Long> requestExpire = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<String, String> petMobs = new HashMap<>();      // id(lower) -> MythicMob
    private final Map<String, String> petNames = new HashMap<>();     // id(lower) -> jméno z ikony
    private final Map<String, String> petIds = new HashMap<>();       // id(lower) -> Id
    private final Map<String, Family> families = new HashMap<>();     // id(lower) -> rodina
    private final Map<Family, List<List<Ability>>> abilityPool = new EnumMap<>(Family.class);
    private YamlConfiguration data;
    private File dataFile;
    private final Random rnd = new Random();
    Battle battle;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "abilities.yml").exists()) saveResource("abilities.yml", false);
        if (!new File(getDataFolder(), "pets.yml").exists()) saveResource("pets.yml", false);
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        loadAll();
        getCommand("petbattle").setExecutor(this);
        getCommand("petbattle").setTabCompleter(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("WylPetBattle 2 zapnut – " + petMobs.size() + " petů, " + abilityPool.size() + " rodin schopností.");
    }

    @Override
    public void onDisable() {
        if (battle != null) { Battle b = battle; b.finish(null, "§cSouboj byl přerušen (restart pluginu)."); b.cleanupEntities(); }
        saveData();
    }

    void saveData() { try { data.save(dataFile); } catch (Exception e) { getLogger().warning("data.yml: " + e.getMessage()); } }

    // ───────────────────────── Načtení ─────────────────────────
    private void loadAll() {
        reloadConfig();
        petMobs.clear(); petNames.clear(); petIds.clear();
        scan(new File(getDataFolder().getParentFile(), "MCPets/Pets"));
        families.clear();
        YamlConfiguration py = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "pets.yml"));
        ConfigurationSection ps = py.getConfigurationSection("pets");
        if (ps != null) for (String k : ps.getKeys(false)) {
            Family f = Family.parse(ps.getString(k));
            if (f != null) families.put(k.toLowerCase(Locale.ROOT), f);
        }
        abilityPool.clear();
        YamlConfiguration ay = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "abilities.yml"));
        ConfigurationSection fs = ay.getConfigurationSection("families");
        if (fs != null) for (String fk : fs.getKeys(false)) {
            Family f = Family.parse(fk);
            if (f == null) continue;
            List<List<Ability>> slots = new ArrayList<>();
            for (int s = 1; s <= 4; s++) {
                List<Ability> list = new ArrayList<>();
                ConfigurationSection ss = fs.getConfigurationSection(fk + "." + s);
                if (ss != null) for (String id : ss.getKeys(false)) {
                    ConfigurationSection as = ss.getConfigurationSection(id);
                    if (as != null) list.add(Ability.of(id, f, as));
                }
                slots.add(list);
            }
            abilityPool.put(f, slots);
        }
    }

    private void scan(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] l = f.listFiles(); if (l != null) for (File c : l) scan(c); return; }
        if (!f.getName().endsWith(".yml")) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            String id = y.getString("Id"), mob = y.getString("MythicMob");
            if (id == null || mob == null) return;
            String k = id.toLowerCase(Locale.ROOT);
            petMobs.put(k, mob);
            petIds.put(k, id);
            String nm = y.getString("Icon.Name", id);
            petNames.put(k, nm == null ? id : nm.replaceAll("§.", "").trim());
        } catch (Throwable ignored) { }
    }

    Family familyOf(String petId) {
        String k = petId.toLowerCase(Locale.ROOT);
        Family f = families.get(k);
        if (f != null) return f;
        String n = (k + " " + petNames.getOrDefault(k, "")).toLowerCase(Locale.ROOT);
        if (n.matches(".*(drak|dragon|drako|wyvern|serpent|basilisk).*")) return Family.DRAK;
        if (n.matches(".*(bot|robot|golem|titan|mech).*")) return Family.MECHANICKY;
        if (n.matches(".*(ghost|fantom|phantom|reaper|undead|skelet|zombie|nemrt).*")) return Family.NEMRTVY;
        if (n.matches(".*(aqua|fish|ryba|frog|zab|penguin|tučň|shark).*")) return Family.VODNI;
        if (n.matches(".*(fire|ohn|ice|frost|ent|flower|kvet|phoenix|fénix).*")) return Family.ELEMENTAL;
        if (n.matches(".*(bird|hawk|griff|gryph|moth|pegas|owl|eagle|bat).*")) return Family.LETAJICI;
        if (n.matches(".*(wolf|cat|lion|tiger|leopard|fox|bear|panda|rex|raptor|lizard).*")) return Family.SELMA;
        if (n.matches(".*(knight|warrior|ninja|paladin|assassin|samurai).*")) return Family.HUMANOID;
        if (n.matches(".*(magic|kitsune|void|rune|angel|lumina).*")) return Family.MAGICKY;
        return Family.ZVIRATKO;
    }

    Ability[] abilitiesFor(String petId, Family f) {
        List<List<Ability>> slots = abilityPool.get(f);
        Ability[] out = new Ability[4];
        int h = Math.abs(petId.toLowerCase(Locale.ROOT).hashCode());
        for (int s = 0; s < 4; s++) {
            List<Ability> l = slots == null || slots.size() <= s ? List.of() : slots.get(s);
            if (l.isEmpty()) {
                YamlConfiguration y = new YamlConfiguration();
                y.set("name", "Úder"); y.set("power", 20); y.set("kind", "MELEE");
                out[s] = Ability.of("uder", f, y);
            } else out[s] = l.get((h >> s) % l.size());
        }
        return out;
    }

    Breed breedOf(UUID player, String petId) {
        String path = "breeds." + player + "." + petId.replace('.', '_');
        Breed b = Breed.of(data.getString(path));
        if (b == null) { b = Breed.random(rnd); data.set(path, b.name()); saveData(); }
        return b;
    }

    // ───────────────────────── Příkazy ─────────────────────────
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 0 || a[0].equalsIgnoreCase("help") || a[0].equalsIgnoreCase("pomoc")) { help(s); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "setarena", "nastav" -> { setArena(s, a); return true; }
            case "reload" -> {
                if (!s.hasPermission("wylpetbattle.admin")) { s.sendMessage(P + "§cNa tohle nemáš oprávnění."); return true; }
                loadAll();
                s.sendMessage(P + "§aNačteno. Petů: §f" + petMobs.size() + "§a, rodin schopností: §f" + abilityPool.size());
                return true;
            }
            case "rodiny", "typy", "families" -> { families(s); return true; }
        }
        if (!(s instanceof Player p)) { s.sendMessage("Jen pro hráče."); return true; }
        switch (sub) {
            case "a" -> { if (battle != null && battle.has(p) && a.length > 1) try { battle.choose(p, Integer.parseInt(a[1]) - 1); } catch (NumberFormatException ignored) { } }
            case "prijmout", "přijmout", "accept" -> accept(p);
            case "odmitnout", "odmítnout", "deny" -> deny(p);
            case "vzdat", "forfeit" -> {
                if (battle != null && battle.has(p)) { Combatant me = battle.of(p); battle.finish(battle.enemy(me).owner, "§e" + p.getName() + " §7se vzdal/a.", battle.enemy(me)); }
                else p.sendMessage(P + "Nejsi v žádném souboji.");
            }
            case "info" -> info(p);
            case "staty", "stats" -> stats(p, a.length > 1 ? a[1] : null);
            case "trenink", "trénink", "training", "bot" -> training(p);
            default -> challenge(p, a[0]);
        }
        return true;
    }

    private void help(CommandSender s) {
        s.sendMessage("§8§m                                                  ");
        s.sendMessage("§d§l⚔ PET BATTLE §7– tahové souboje petů (jako ve WoW)");
        s.sendMessage("§f/pb <hráč> §7– vyzvi hráče §8| §f/pb prijmout §7/ §f/pb odmitnout");
        s.sendMessage("§f/pb trenink §7– souboj proti počítači");
        s.sendMessage("§f/pb info §7– rodina, plemeno, staty a schopnosti tvého peta");
        s.sendMessage("§f/pb rodiny §7– kdo je silný proti komu §8| §f/pb staty §7– výhry a prohry");
        s.sendMessage("§f/pb vzdat §7– vzdát souboj");
        s.sendMessage("§7V souboji vybíráš schopnost klávesami §f1–4 §7nebo kliknutím v chatu.");
        if (s.hasPermission("wylpetbattle.admin")) s.sendMessage("§c/pb setarena <pet1|pet2|hrac1|hrac2>§7, §c/pb reload");
        s.sendMessage("§8§m                                                  ");
    }

    private void setArena(CommandSender s, String[] a) {
        if (!s.hasPermission("wylpetbattle.admin")) { s.sendMessage(P + "§cNa tohle nemáš oprávnění."); return; }
        if (!(s instanceof Player p)) { s.sendMessage("Jen pro hráče."); return; }
        if (a.length < 2 || !List.of("pet1", "pet2", "hrac1", "hrac2").contains(a[1].toLowerCase(Locale.ROOT))) {
            s.sendMessage(P + "Použití: §f/pb setarena <pet1|pet2|hrac1|hrac2>");
            s.sendMessage(P + "§8pet1/pet2 = kde stojí peti (6–8 bloků od sebe), hrac1/hrac2 = odkud se hráči dívají.");
            return;
        }
        Location l = p.getLocation();
        getConfig().set("arena." + a[1].toLowerCase(Locale.ROOT), l.getWorld().getName() + "," + l.getX() + "," + l.getY() + "," + l.getZ() + "," + l.getYaw() + "," + l.getPitch());
        saveConfig();
        s.sendMessage(P + "§aBod §f" + a[1] + " §anastaven.");
    }

    private void families(CommandSender s) {
        s.sendMessage("§8§m                                                  ");
        s.sendMessage("§d§lRodiny petů §7– útok typu je §a+50 % §7silný a §c−33 % §7slabý:");
        for (Family f : Family.values()) {
            s.sendMessage(f.colored() + " §8» §asilný proti " + f.strongVs().colored() + " §8| §cslabý proti " + f.weakVs().colored());
            s.sendMessage("   §8✦ §7" + f.passive);
        }
        s.sendMessage("§8§m                                                  ");
    }

    private void stats(Player p, String other) {
        UUID u = p.getUniqueId(); String n = p.getName();
        if (other != null) { Player o = Bukkit.getPlayerExact(other); if (o != null) { u = o.getUniqueId(); n = o.getName(); } }
        int w = data.getInt("stats." + u + ".wins"), l = data.getInt("stats." + u + ".losses"), tw = data.getInt("stats." + u + ".training-wins");
        p.sendMessage(P + "§f" + n + "§7: §a" + w + " výher §7/ §c" + l + " proher §8| §7trénink: §f" + tw + " výher");
    }

    private void info(Player p) {
        Combatant c = combatantOf(p);
        if (c == null) { p.sendMessage(P + "§cNejdřív si vyvolej peta (§f/pets§c)."); return; }
        p.sendMessage("§8§m                                                  ");
        p.sendMessage("§d§l" + c.name + " §8| " + c.family.colored() + " §8| §7lvl §f" + c.level + " §8| " + c.breed.label());
        p.sendMessage("§c❤ Život §f" + (int) c.maxHp + "   §6⚔ Síla §f" + (int) c.power + "   §b» Rychlost §f" + (int) c.speed);
        p.sendMessage("§7Pasivka: §f" + c.family.passive);
        p.sendMessage("§7Útoky jsou §asilné proti " + c.family.strongVs().colored() + "§7, §cslabé proti " + c.family.weakVs().colored());
        for (int i = 0; i < 4; i++) {
            Ability ab = c.abilities[i];
            Component line = LEG.deserialize("§e" + (i + 1) + " §f" + ab.name + " §8– " + ab.summary().replace("\n", " §8– "))
                    .hoverEvent(HoverEvent.showText(LEG.deserialize("§f§l" + ab.name + "\n" + ab.summary())));
            p.sendMessage(line);
        }
        p.sendMessage("§8§m                                                  ");
    }

    Combatant combatantOf(Player p) {
        String id = ph(p, "%mcpets_pet_id%");
        if (id == null || id.isEmpty() || id.contains("%")) return null;
        String k = id.toLowerCase(Locale.ROOT);
        String mob = petMobs.get(k);
        if (mob == null) { loadAll(); mob = petMobs.get(k); }
        if (mob == null) return null;
        String nm = ph(p, "%mcpets_pet_name%");
        String name = (nm == null || nm.isBlank() || nm.contains("%")) ? petNames.getOrDefault(k, id) : nm.replaceAll("§.", "");
        if (name.contains("'s Pet") || name.isBlank()) name = petNames.getOrDefault(k, id);
        int level = 1;
        String lv = ph(p, "%mcpets_pet_level_index%");
        if (lv != null) { String d = lv.replaceAll("[^0-9]", ""); if (!d.isEmpty()) try { level = Math.max(1, Math.min(200, Integer.parseInt(d))); } catch (NumberFormatException ignored) { } }
        Family f = familyOf(id);
        return new Combatant(p, p.getName(), id, mob, name, f, breedOf(p.getUniqueId(), id), level, abilitiesFor(id, f));
    }

    private String ph(Player p, String s) {
        try { return PlaceholderAPI.setPlaceholders(p, s); } catch (Throwable t) { return null; }
    }

    private boolean arenaReady() {
        for (String k : new String[]{"pet1", "pet2", "hrac1"}) if (loc("arena." + k) == null) return false;
        return true;
    }

    Location loc(String path) {
        String v = getConfig().getString(path);
        if (v == null) return null;
        String[] x = v.split(",");
        if (x.length < 6) return null;
        World w = Bukkit.getWorld(x[0]);
        if (w == null) return null;
        try { return new Location(w, Double.parseDouble(x[1]), Double.parseDouble(x[2]), Double.parseDouble(x[3]), Float.parseFloat(x[4]), Float.parseFloat(x[5])); }
        catch (NumberFormatException e) { return null; }
    }

    private long cooldownLeft(Player p) {
        Long t = cooldown.get(p.getUniqueId());
        return t == null ? 0 : Math.max(0, (t - System.currentTimeMillis()) / 1000);
    }

    private boolean canStart(Player p) {
        if (!arenaReady()) { p.sendMessage(P + "§cAréna zatím není nastavená. Napiš adminovi."); return false; }
        if (battle != null) { p.sendMessage(P + "§cAréna je obsazená, zkus to za chvíli."); return false; }
        long cd = cooldownLeft(p);
        if (cd > 0) { p.sendMessage(P + "§cDalší souboj můžeš za §f" + cd + " s§c."); return false; }
        return true;
    }

    private void challenge(Player p, String targetName) {
        Player t = Bukkit.getPlayerExact(targetName);
        if (t == null) { p.sendMessage(P + "§cHráč §f" + targetName + " §cnení online. §7(/pb help)"); return; }
        if (t.getUniqueId().equals(p.getUniqueId())) { p.sendMessage(P + "§cNemůžeš vyzvat sám sebe – zkus §f/pb trenink§c."); return; }
        if (!canStart(p)) return;
        Combatant mine = combatantOf(p);
        if (mine == null) { p.sendMessage(P + "§cNejdřív si vyvolej peta (§f/pets§c)."); return; }
        requests.put(t.getUniqueId(), p.getUniqueId());
        requestExpire.put(t.getUniqueId(), System.currentTimeMillis() + 60_000L);
        p.sendMessage(P + "Vyzval/a jsi §f" + t.getName() + " §7na souboj petů. Výzva platí 60 s.");
        t.sendMessage("§8§m                                                  ");
        t.sendMessage(P + "§f" + p.getName() + " §7tě vyzývá na §d⚔ Pet Battle§7!");
        t.sendMessage("§7Jeho pet: " + mine.family.colored() + " §f" + mine.name + " §8(lvl " + mine.level + ")");
        t.sendMessage(LEG.deserialize("§a§l[PŘIJMOUT]").clickEvent(ClickEvent.runCommand("/pb prijmout")).hoverEvent(HoverEvent.showText(LEG.deserialize("§7Musíš mít vyvolaného peta")))
                .append(Component.text("   "))
                .append(LEG.deserialize("§c§l[ODMÍTNOUT]").clickEvent(ClickEvent.runCommand("/pb odmitnout"))));
        t.sendMessage("§8§m                                                  ");
    }

    private void accept(Player t) {
        UUID from = requests.remove(t.getUniqueId());
        Long exp = requestExpire.remove(t.getUniqueId());
        if (from == null || exp == null || exp < System.currentTimeMillis()) { t.sendMessage(P + "Nemáš žádnou platnou výzvu."); return; }
        Player p = Bukkit.getPlayer(from);
        if (p == null) { t.sendMessage(P + "§cVyzyvatel už není online."); return; }
        if (!canStart(t)) return;
        Combatant a = combatantOf(p), b = combatantOf(t);
        if (a == null) { t.sendMessage(P + "§c" + p.getName() + " nemá vyvolaného peta."); p.sendMessage(P + "§cSouboj se nespustil – vyvolej si peta."); return; }
        if (b == null) { t.sendMessage(P + "§cNejdřív si vyvolej peta (§f/pets§c), pak tě musí vyzvat znova."); p.sendMessage(P + "§c" + t.getName() + " nemá vyvolaného peta."); return; }
        begin(a, b, false);
    }

    private void deny(Player t) {
        UUID from = requests.remove(t.getUniqueId());
        requestExpire.remove(t.getUniqueId());
        if (from == null) { t.sendMessage(P + "Nemáš žádnou výzvu."); return; }
        t.sendMessage(P + "Výzvu jsi odmítl/a.");
        Player o = Bukkit.getPlayer(from);
        if (o != null) o.sendMessage(P + "§f" + t.getName() + " §7výzvu odmítl/a.");
    }

    private void training(Player p) {
        if (!canStart(p)) return;
        Combatant a = combatantOf(p);
        if (a == null) { p.sendMessage(P + "§cNejdřív si vyvolej peta (§f/pets§c)."); return; }
        List<String> keys = new ArrayList<>(petMobs.keySet());
        if (keys.isEmpty()) { p.sendMessage(P + "§cNenašel jsem žádné pety."); return; }
        String k = keys.get(rnd.nextInt(keys.size()));
        String id = petIds.getOrDefault(k, k);
        Family f = familyOf(id);
        int lvl = Math.max(1, Math.min(200, a.level + rnd.nextInt(7) - 3));
        Combatant b = new Combatant(null, "Trenér", id, petMobs.get(k), petNames.getOrDefault(k, id), f, Breed.random(rnd), lvl, abilitiesFor(id, f));
        begin(a, b, true);
    }

    private void begin(Combatant a, Combatant b, boolean training) {
        // skutečné pety odvoláme, v aréně bojují jejich kopie
        for (Combatant c : new Combatant[]{a, b}) if (c.owner != null) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mcpets revoke " + c.owner.getName());
        Battle bt = new Battle(this, a, b, training);
        battle = bt;
        if (!bt.start()) {
            battle = null;
            for (Combatant c : new Combatant[]{a, b}) if (c.owner != null) {
                c.owner.sendMessage(P + "§cNepodařilo se vyvolat pety do arény. Napiš adminovi.");
                resummon(c);
            }
        }
    }

    LivingEntity spawnCopy(String mob, Location at) {
        if (at == null) return null;
        Set<UUID> before = new HashSet<>();
        for (Entity e : at.getWorld().getNearbyEntities(at, 3, 3, 3)) before.add(e.getUniqueId());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mm m spawn " + mob + " 1 " + at.getWorld().getName() + "," + at.getX() + "," + at.getY() + "," + at.getZ());
        LivingEntity best = null; double bd = 99;
        for (Entity e : at.getWorld().getNearbyEntities(at, 3, 3, 3)) {
            if (before.contains(e.getUniqueId()) || !(e instanceof LivingEntity le) || e instanceof Player) continue;
            double d = e.getLocation().distance(at);
            if (d < bd) { bd = d; best = le; }
        }
        return best;
    }

    // ───────────────────────── Konec souboje ─────────────────────────
    void onFinish(Battle b, Combatant winner, Combatant loser) {
        long cd = System.currentTimeMillis() + getConfig().getInt("battle.cooldown-seconds", 60) * 1000L;
        for (Player p : b.players()) cooldown.put(p.getUniqueId(), cd);
        if (winner == null) return;
        if (winner.owner != null) {
            String path = "stats." + winner.owner.getUniqueId() + (b.training ? ".training-wins" : ".wins");
            data.set(path, data.getInt(path) + 1);
        }
        if (!b.training && loser.owner != null) {
            String path = "stats." + loser.owner.getUniqueId() + ".losses";
            data.set(path, data.getInt(path) + 1);
        }
        saveData();
    }

    void afterBattle(Battle b) {
        for (Combatant c : new Combatant[]{b.a, b.b}) if (c.owner != null && c.owner.isOnline()) resummon(c);
        // odměny + XP petům
        Combatant w = b.result;
        final Combatant win = w;
        for (Combatant c : new Combatant[]{b.a, b.b}) {
            if (c.owner == null || !c.owner.isOnline()) continue;
            boolean won = c == win;
            int xp = getConfig().getInt("rewards.xp." + (b.training ? "training-" : "") + (won ? "win" : "lose"), won ? 300 : 100);
            if (!limitOk(c.owner)) { c.owner.sendMessage(P + "§eDnešní limit odměn máš vyčerpaný – souboj se počítá jen pro slávu."); continue; }
            Player o = c.owner;
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (xp > 0 && givePetXp(o.getUniqueId(), c.petId, xp)) o.sendMessage(P + "§f" + c.name + " §7získal §a+" + xp + " XP§7.");
            }, 50L);
            if (won) {
                List<String> cmds = getConfig().getStringList(b.training ? "rewards.training-winner-commands" : "rewards.winner-commands");
                for (String cmd : cmds) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{winner}", o.getName()).replace("{loser}", b.enemy(c).ownerName));
                String msg = getConfig().getString(b.training ? "rewards.training-message" : "rewards.message", "");
                if (msg != null && !msg.isEmpty()) o.sendMessage(P + msg.replace("&", "§"));
            }
        }
    }

    private boolean limitOk(Player p) {
        String today = LocalDate.now().toString();
        String path = "daily." + p.getUniqueId();
        if (!today.equals(data.getString(path + ".day"))) { data.set(path + ".day", today); data.set(path + ".count", 0); }
        int got = data.getInt(path + ".count");
        if (got >= getConfig().getInt("rewards.max-per-day", 15)) return false;
        data.set(path + ".count", got + 1);
        saveData();
        return true;
    }

    private void resummon(Combatant c) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (c.owner != null && c.owner.isOnline())
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mcpets spawn " + c.petId + " " + c.owner.getName() + " true -s");
        }, 10L);
    }

    /** Přičte XP petovi přes MCPets (reflexí) – jen když je pet přivolaný. */
    private boolean givePetXp(UUID u, String petId, double xp) {
        try {
            org.bukkit.plugin.Plugin mp = Bukkit.getPluginManager().getPlugin("MCPets");
            if (mp == null || !mp.isEnabled()) return false;
            Class<?> sc = Class.forName("fr.nocsy.mcpets.data.livingpets.PetStats", true, mp.getClass().getClassLoader());
            Object st = sc.getMethod("get", String.class, UUID.class).invoke(null, petId, u);
            if (st == null) return false;
            Object pet = sc.getMethod("getPet").invoke(st);
            if (pet == null || !(Boolean) pet.getClass().getMethod("isStillHere").invoke(pet)) return false;
            sc.getMethod("addExperience", double.class).invoke(st, xp);
            return true;
        } catch (Throwable t) {
            getLogger().warning("Pet XP: " + t);
            return false;
        }
    }

    // ───────────────────────── Události ─────────────────────────
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (battle == null) return;
        if (battle.isArenaEntity(e.getEntity())) e.setCancelled(true);
        else if (e.getEntity() instanceof Player p && battle.has(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onHeld(PlayerItemHeldEvent e) {
        if (battle == null || !battle.has(e.getPlayer())) return;
        int s = e.getNewSlot();
        e.setCancelled(true);
        if (s <= 3) battle.choose(e.getPlayer(), s);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        requests.remove(e.getPlayer().getUniqueId());
        if (battle != null && battle.has(e.getPlayer())) {
            Combatant me = battle.of(e.getPlayer());
            battle.finish(battle.enemy(me).owner, "§e" + e.getPlayer().getName() + " §7se odpojil/a.", battle.enemy(me));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            String pre = a[0].toLowerCase(Locale.ROOT);
            for (String x : new String[]{"prijmout", "odmitnout", "vzdat", "trenink", "info", "rodiny", "staty", "help"}) if (x.startsWith(pre)) out.add(x);
            if (s.hasPermission("wylpetbattle.admin")) for (String x : new String[]{"setarena", "reload"}) if (x.startsWith(pre)) out.add(x);
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase(Locale.ROOT).startsWith(pre)) out.add(p.getName());
        } else if (a.length == 2 && a[0].equalsIgnoreCase("setarena")) out.addAll(List.of("pet1", "pet2", "hrac1", "hrac2"));
        return out;
    }
}
