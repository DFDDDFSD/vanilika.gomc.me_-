package ru.settlement;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class SettlementPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[\\p{L}0-9_ \\-]+$");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final List<Integer> DEFAULT_SIZES = List.of(10, 20, 40, 80, 100, 140, 180, 200, 250);

    private Economy economy;
    private QuestManager quests;
    private Menus menus;
    private RewardManager rewards;
    private RaidManager raids;
    private int tickCount = 0;
    private final Map<String, Map<Long, Settlement>> treeIndex = new HashMap<>();
    private final Map<UUID, Long> tpCooldown = new HashMap<>();
    private final Map<UUID, String> pendingCreate = new HashMap<>();
    private final Set<UUID> awaitingName = ConcurrentHashMap.newKeySet();
    private File dataFile;
    private boolean dirty;
    private List<Integer> sizes = DEFAULT_SIZES;

    private final Map<String, Settlement> settlements = new LinkedHashMap<>();
    private final Map<UUID, String> lastSettlement = new HashMap<>();

    // ====================== запуск ======================

    @Override
    public void onEnable() {
        saveDefaultConfig();

        if (!setupEconomy()) {
            // EssentialsX мог ещё не успеть зарегистрировать экономику — повторяем после запуска сервера
            getLogger().warning("Экономика пока не найдена, проверю ещё раз после загрузки всех плагинов...");
            Bukkit.getScheduler().runTask(this, () -> {
                if (!setupEconomy()) {
                    getLogger().severe("Vault есть, но плагина экономики (например EssentialsX) нет или он не подключён к Vault!");
                    getServer().getPluginManager().disablePlugin(this);
                } else {
                    getLogger().info("Экономика подключена: " + economy.getName());
                }
            });
        } else {
            getLogger().info("Экономика подключена: " + economy.getName());
        }

        loadSizes();
        quests = new QuestManager(this);
        quests.load();
        menus = new Menus(this);
        rewards = new RewardManager(this);
        rewards.reloadConfig();
        raids = new RaidManager(this);

        dataFile = new File(getDataFolder(), "data.yml");
        loadData();
        rebuildTreeIndex();

        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("poselenie");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        // раз в секунду: нападения, таймеры в меню; реже — аура и сохранение
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            tickCount++;
            raids.tick();
            menus.refreshTimers();
            if (tickCount % 4 == 0) applyAura();
            if (tickCount % 30 == 0 && dirty) saveNow();
        }, 20L, 20L);

        getLogger().info("Загружено поселений: " + settlements.size());
    }

    @Override
    public void onDisable() {
        if (raids != null) raids.shutdown();
        if (dataFile != null) saveNow();
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    private void loadSizes() {
        List<Integer> list = getConfig().getIntegerList("sizes");
        if (list.isEmpty()) list = DEFAULT_SIZES;
        if (list.size() > 9) {
            getLogger().warning("В sizes больше 9 уровней — лишние будут проигнорированы.");
            list = list.subList(0, 9);
        }
        sizes = new ArrayList<>(list);
    }

    // ====================== доступ к данным ======================

    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public QuestManager quests() {
        return quests;
    }

    public Settlement getSettlement(String key) {
        return settlements.get(key);
    }

    public Collection<Settlement> allSettlements() {
        return settlements.values();
    }

    public RewardManager rewards() {
        return rewards;
    }

    public RaidManager raids() {
        return raids;
    }

    public Economy economy() {
        return economy;
    }

    public List<Player> onlineMembers(Settlement s) {
        List<Player> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (s.belongs(p.getUniqueId())) out.add(p);
        }
        return out;
    }

    public List<Settlement> top(int limit) {
        List<Settlement> list = new ArrayList<>(settlements.values());
        list.sort(Comparator.<Settlement>comparingInt(x -> -x.level)
                .thenComparingInt(x -> -x.raidsWon)
                .thenComparing(x -> x.name));
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private long raidIntervalMs() {
        return getConfig().getLong("raid.interval-minutes", 90) * 60_000L;
    }

    // ---------- дерево ----------

    private void rebuildTreeIndex() {
        treeIndex.clear();
        for (Settlement s : settlements.values()) {
            if (!s.hasTree) {
                s.treeKeys = Collections.emptySet();
                continue;
            }
            s.treeKeys = Tree.keys(s.baseX(), s.baseY(), s.baseZ(), s.tree());
            Map<Long, Settlement> m = treeIndex.computeIfAbsent(s.world, k -> new HashMap<>());
            for (long k : s.treeKeys) m.put(k, s);
        }
    }

    private Settlement treeAt(Block b) {
        Map<Long, Settlement> m = treeIndex.get(b.getWorld().getName());
        return m == null ? null : m.get(Tree.pack(b.getX(), b.getY(), b.getZ()));
    }

    private Material treeMaterial(String path, Material def) {
        Material m = Material.matchMaterial(getConfig().getString(path, def.name()));
        return m == null ? def : m;
    }

    // ---------- телепорт ----------

    private Location homeLocation(World w, Settlement s) {
        int bx = s.baseX(), bz = s.baseZ(), by = s.baseY();
        int[][] offs = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int[] o : offs) {
            int y = Tree.groundY(w, bx + o[0], bz + o[1], by, 4, 6);
            if (y != Integer.MIN_VALUE) return new Location(w, bx + o[0] + 0.5, y, bz + o[1] + 0.5);
        }
        return new Location(w, bx + 2.5, by, bz + 0.5);
    }

    public void teleportHome(Player p, Settlement s) {
        if (!s.belongs(p.getUniqueId())) {
            msg(p, "&cВы не состоите в этом поселении.");
            return;
        }
        World w = Bukkit.getWorld(s.world);
        if (w == null) {
            msg(p, "&cМир поселения недоступен.");
            return;
        }
        long cd = getConfig().getLong("teleport.cooldown-seconds", 120) * 1000L;
        long now = System.currentTimeMillis();
        Long last = tpCooldown.get(p.getUniqueId());
        if (!p.hasPermission("settlement.admin") && last != null && now - last < cd) {
            msg(p, "&cТелепорт будет доступен через &f" + ((cd - (now - last)) / 1000 + 1) + " &cсек.");
            return;
        }
        p.teleport(homeLocation(w, s));
        tpCooldown.put(p.getUniqueId(), now);
        msg(p, "&dВы телепортированы к дереву поселения &e" + s.name + "&d.");
    }

    // ---------- аура ----------

    private void applyAura() {
        if (!getConfig().getBoolean("aura.enabled", true)) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Settlement s = getAt(p.getLocation());
            if (s == null || !s.belongs(p.getUniqueId())) continue;
            aura(p, PotionEffectType.REGENERATION, "aura.regeneration-level", 2, s.level);
            aura(p, PotionEffectType.HASTE, "aura.haste-level", 4, s.level);
            aura(p, PotionEffectType.SPEED, "aura.speed-level", 6, s.level);
            aura(p, PotionEffectType.RESISTANCE, "aura.resistance-level", 8, s.level);
        }
    }

    private void aura(Player p, PotionEffectType type, String path, int def, int level) {
        int min = getConfig().getInt(path, def);
        if (min > 0 && level >= min) {
            p.addPotionEffect(new PotionEffect(type, 140, 0, true, false, false));
        }
    }

    public int maxLevel() {
        return sizes.size();
    }

    public int sizeOfLevel(int level) {
        int idx = Math.max(1, Math.min(level, sizes.size())) - 1;
        return sizes.get(idx);
    }

    public int sizeOf(Settlement s) {
        return sizeOfLevel(s.level);
    }

    private Settlement getAt(Location loc) {
        for (Settlement s : settlements.values()) {
            if (s.contains(loc, sizeOf(s))) return s;
        }
        return null;
    }

    /** Поселение, пересекающееся с квадратом size x size вокруг (x, z) */
    private Settlement conflict(Settlement self, String world, double x, double z, int size) {
        for (Settlement o : settlements.values()) {
            if (o == self || !o.world.equals(world)) continue;
            double min = (size + sizeOf(o)) / 2.0;
            if (Math.abs(x - o.x) < min && Math.abs(z - o.z) < min) return o;
        }
        return null;
    }

    /** Поселение игрока: то, в котором он стоит, иначе своё, иначе где он участник */
    private Settlement findFor(Player p) {
        Settlement at = getAt(p.getLocation());
        if (at != null && at.belongs(p.getUniqueId())) return at;
        Settlement member = null;
        for (Settlement s : settlements.values()) {
            if (s.owner.equals(p.getUniqueId())) return s;
            if (member == null && s.belongs(p.getUniqueId())) member = s;
        }
        return member;
    }

    private Settlement findOwned(Player p) {
        Settlement at = getAt(p.getLocation());
        if (at != null && at.owner.equals(p.getUniqueId())) return at;
        for (Settlement s : settlements.values()) {
            if (s.owner.equals(p.getUniqueId())) return s;
        }
        return null;
    }

    // ====================== сохранение ======================

    private void loadData() {
        settlements.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(dataFile);
        rewards.load(yml);
        ConfigurationSection root = yml.getConfigurationSection("settlements");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(k);
            if (c == null) continue;
            try {
                Settlement s = new Settlement(
                        c.getString("name"),
                        UUID.fromString(Objects.requireNonNull(c.getString("owner"))),
                        c.getString("owner-name", "???"),
                        c.getString("world"),
                        c.getDouble("x"), c.getDouble("y"), c.getDouble("z"));
                s.level = Math.max(1, Math.min(c.getInt("level", 1), sizes.size()));
                s.hasTree = c.getBoolean("has-tree", false);
                s.treeType = c.getString("tree-type", "CHERRY");
                s.raidsWon = c.getInt("raids-won", 0);
                s.nextRaid = c.getLong("next-raid", 0);
                if (s.nextRaid == 0) s.nextRaid = System.currentTimeMillis() + raidIntervalMs();

                ConfigurationSection mem = c.getConfigurationSection("members");
                if (mem != null) {
                    for (String id : mem.getKeys(false)) {
                        s.members.put(UUID.fromString(id), mem.getString(id, "???"));
                    }
                }
                ConfigurationSection prog = c.getConfigurationSection("progress");
                if (prog != null) {
                    for (String qid : prog.getKeys(false)) s.progress.put(qid, prog.getLong(qid));
                }
                settlements.put(k, s);
            } catch (Exception e) {
                getLogger().warning("Не удалось загрузить поселение " + k + ": " + e.getMessage());
            }
        }
    }

    public void saveNow() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Map.Entry<String, Settlement> e : settlements.entrySet()) {
            String p = "settlements." + e.getKey() + ".";
            Settlement s = e.getValue();
            yml.set(p + "name", s.name);
            yml.set(p + "owner", s.owner.toString());
            yml.set(p + "owner-name", s.ownerName);
            yml.set(p + "world", s.world);
            yml.set(p + "x", s.x);
            yml.set(p + "y", s.y);
            yml.set(p + "z", s.z);
            yml.set(p + "level", s.level);
            yml.set(p + "has-tree", s.hasTree);
            yml.set(p + "tree-type", s.treeType);
            yml.set(p + "raids-won", s.raidsWon);
            yml.set(p + "next-raid", s.nextRaid);
            for (Map.Entry<UUID, String> m : s.members.entrySet()) {
                yml.set(p + "members." + m.getKey(), m.getValue());
            }
            for (Map.Entry<String, Long> pr : s.progress.entrySet()) {
                yml.set(p + "progress." + pr.getKey(), pr.getValue());
            }
        }
        rewards.save(yml);
        try {
            yml.save(dataFile);
            dirty = false;
        } catch (IOException ex) {
            getLogger().severe("Не удалось сохранить data.yml: " + ex.getMessage());
        }
    }

    // ====================== сообщения ======================

    private Component color(String text) {
        return LEGACY.deserialize(text);
    }

    public void msg(CommandSender to, String text) {
        to.sendMessage(color(text));
    }

    public String money(double amount) {
        return economy.format(amount);
    }

    private Component targetName(Quest q) {
        switch (q.type()) {
            case BREAK, DELIVER -> {
                Material m = Material.matchMaterial(q.target());
                if (m != null) return Component.translatable(m.translationKey());
            }
            case KILL -> {
                EntityType et = QuestManager.entityType(q.target());
                if (et != null) return Component.translatable(et.translationKey());
            }
            default -> {
            }
        }
        return Component.text(q.target());
    }

    /** Описание задания (без цвета) */
    public Component describe(Quest q) {
        return switch (q.type()) {
            case BREAK -> Component.text("Добыть ").append(targetName(q)).append(Component.text(" ×" + q.amount()));
            case KILL -> Component.text("Убить ").append(targetName(q)).append(Component.text(" ×" + q.amount()));
            case DELIVER -> Component.text("Сдать ").append(targetName(q)).append(Component.text(" ×" + q.amount()));
            case PAY -> Component.text("Внести " + money(q.amount()));
        };
    }

    // ====================== вход в поселение ======================

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()
                && from.getWorld() == to.getWorld()) return;

        Player player = event.getPlayer();
        Settlement now = getAt(to);
        String nowKey = now == null ? null : key(now.name);
        String prevKey = lastSettlement.get(player.getUniqueId());
        if (Objects.equals(nowKey, prevKey)) return;

        if (nowKey == null) lastSettlement.remove(player.getUniqueId());
        else lastSettlement.put(player.getUniqueId(), nowKey);

        if (now != null) {
            player.showTitle(Title.title(
                    color("&aВы вошли в поселение &e" + now.name),
                    color("&7глава: &f" + now.ownerName),
                    Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofMillis(800))));
            player.sendMessage(color("&aВы вошли в поселение &e" + now.name + "&a, глава: &f" + now.ownerName));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastSettlement.remove(event.getPlayer().getUniqueId());
        awaitingName.remove(event.getPlayer().getUniqueId());
        pendingCreate.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        for (Settlement s : settlements.values()) {
            if (s.owner.equals(p.getUniqueId()) && !s.ownerName.equals(p.getName())) {
                s.ownerName = p.getName();
                dirty = true;
            }
            if (s.members.containsKey(p.getUniqueId()) && !p.getName().equals(s.members.get(p.getUniqueId()))) {
                s.members.put(p.getUniqueId(), p.getName());
                dirty = true;
            }
        }
        // напоминание о ежедневной награде
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            boolean any = settlements.values().stream().anyMatch(x -> x.belongs(p.getUniqueId()));
            if (any && rewards.canClaim(p.getUniqueId())) {
                msg(p, "&d✿ &fЕжедневная награда поселения готова! Нажмите на дерево или напишите &e/pos rewards");
            }
        }, 60L);
    }

    // ====================== прогресс заданий ======================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        addProgress(e.getPlayer(), QuestType.BREAK, e.getBlock().getType().name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRaiderDamage(EntityDamageByEntityEvent e) {
        raids.onDamage(e);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) raids.cleanStale(en);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        raids.onDeath(e);
        Player killer = e.getEntity().getKiller();
        if (killer == null) return;
        String type = e.getEntityType().getKey().getKey().toUpperCase(Locale.ROOT);
        addProgress(killer, QuestType.KILL, type, 1);
    }

    private void addProgress(Player p, QuestType type, String target, long amount) {
        for (Settlement s : settlements.values()) {
            if (!s.belongs(p.getUniqueId())) continue;
            for (Quest q : quests.get(s.level)) {
                if (q.type() == type && q.target().equalsIgnoreCase(target)) {
                    applyProgress(p, s, q, amount);
                }
            }
        }
    }

    private void applyProgress(Player p, Settlement s, Quest q, long add) {
        long cur = s.progress.getOrDefault(q.id(), 0L);
        long now = Math.min(q.amount(), cur + add);
        if (now == cur) return;
        s.progress.put(q.id(), now);
        dirty = true;
        if (now >= q.amount()) {
            p.sendMessage(color("&a✔ Задание выполнено: ").append(describe(q).color(NamedTextColor.YELLOW)));
            if (allDone(s) && s.level < maxLevel()) {
                p.sendMessage(color("&6Все задания уровня выполнены! Глава может улучшить поселение: &e/pos"));
            }
        }
    }

    public int[] questStats(Settlement s) {
        List<Quest> list = quests.get(s.level);
        int done = 0;
        for (Quest q : list) {
            if (s.progress.getOrDefault(q.id(), 0L) >= q.amount()) done++;
        }
        return new int[]{done, list.size()};
    }

    public boolean allDone(Settlement s) {
        int[] st = questStats(s);
        return st[0] == st[1];
    }

    public void deliver(Player p, Settlement s, Quest q) {
        long need = q.amount() - s.progress.getOrDefault(q.id(), 0L);
        if (need <= 0) {
            msg(p, "&7Это задание уже выполнено.");
            return;
        }
        Material mat = Material.matchMaterial(q.target());
        if (mat == null) return;

        long taken = 0;
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && taken < need; i++) {
            ItemStack st = contents[i];
            if (st == null || st.getType() != mat || st.hasItemMeta()) continue;
            int take = (int) Math.min(st.getAmount(), need - taken);
            taken += take;
            if (take == st.getAmount()) contents[i] = null;
            else st.setAmount(st.getAmount() - take);
        }
        if (taken == 0) {
            msg(p, "&cУ вас нет нужных предметов (предметы с названием/чарами не принимаются).");
            return;
        }
        p.getInventory().setStorageContents(contents);
        msg(p, "&aСдано предметов: &e" + taken);
        applyProgress(p, s, q, taken);
    }

    public void pay(Player p, Settlement s, Quest q) {
        long need = q.amount() - s.progress.getOrDefault(q.id(), 0L);
        if (need <= 0) {
            msg(p, "&7Это задание уже выполнено.");
            return;
        }
        long can = (long) Math.min((double) need, Math.floor(economy.getBalance(p)));
        if (can <= 0) {
            msg(p, "&cУ вас нет денег.");
            return;
        }
        EconomyResponse r = economy.withdrawPlayer(p, can);
        if (!r.transactionSuccess()) {
            msg(p, "&cНе удалось списать деньги: " + r.errorMessage);
            return;
        }
        msg(p, "&aВнесено: &e" + money(can));
        applyProgress(p, s, q, can);
    }

    public void tryUpgrade(Player p, Settlement s) {
        if (!s.owner.equals(p.getUniqueId())) {
            msg(p, "&cУлучшать поселение может только глава.");
            return;
        }
        if (s.level >= maxLevel()) {
            msg(p, "&7Поселение уже максимального уровня.");
            return;
        }
        if (!allDone(s)) {
            msg(p, "&cСначала выполните все задания текущего уровня.");
            return;
        }
        int newSize = sizeOfLevel(s.level + 1);
        Settlement c = conflict(s, s.world, s.x, s.z, newSize);
        if (c != null) {
            msg(p, "&cНельзя улучшить: новая территория (" + newSize + "×" + newSize
                    + ") пересекается с поселением &e" + c.name + "&c.");
            return;
        }
        s.level++;
        saveNow();

        Component title = color("&6Поселение улучшено!");
        Component sub = color("&7Уровень &e" + s.level + " &7— &e" + newSize + "×" + newSize);
        for (UUID id : collectIds(s)) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) {
                m.showTitle(Title.title(title, sub));
                msg(m, "&6Поселение &e" + s.name + " &6достигло уровня &e" + s.level + " &6(" + newSize + "×" + newSize + ")!");
            }
        }
    }

    private Set<UUID> collectIds(Settlement s) {
        Set<UUID> ids = new HashSet<>(s.members.keySet());
        ids.add(s.owner);
        return ids;
    }

    // ====================== защита дерева ======================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTreeBreak(BlockBreakEvent e) {
        Settlement s = treeAt(e.getBlock());
        if (s != null) {
            e.setCancelled(true);
            msg(e.getPlayer(), "&cЭто дерево поселения &e" + s.name + "&c — его нельзя сломать.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTreeInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        Settlement s = treeAt(b);
        if (s == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (s.belongs(p.getUniqueId())) {
            menus.openHub(p, s);
        } else {
            msg(p, "&dЭто дерево поселения &e" + s.name + "&d. Глава: &f" + s.ownerName
                    + "&d, уровень: &f" + s.level + "&d.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> treeAt(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> treeAt(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) {
            if (treeAt(b) != null) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) {
            if (treeAt(b) != null) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (treeAt(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (treeAt(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent e) {
        if (treeAt(e.getBlock()) != null) e.setCancelled(true);
    }

    // ====================== GUI события ======================

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Menus.MenuHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;
        menus.handleClick(p, h, e.getRawSlot());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder(false) instanceof Menus.MenuHolder) e.setCancelled(true);
    }

    // ====================== команды ======================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) {
                Settlement s = findFor(p);
                if (s != null) menus.openHub(p, s);
                else menus.openCreate(p);
                return true;
            }
            sendHelp(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create", "создать" -> handleCreate(sender, label, args);
            case "menu", "меню" -> handleMenu(sender);
            case "home", "дом" -> handleHome(sender);
            case "rewards", "награды" -> handleRewards(sender);
            case "top", "топ" -> handleTop(sender);
            case "delete", "удалить" -> handleDelete(sender, label, args);
            case "info", "инфо" -> handleInfo(sender, label, args);
            case "list", "список" -> handleList(sender);
            case "add", "добавить" -> handleAdd(sender, label, args);
            case "kick", "выгнать" -> handleKick(sender, label, args);
            case "admin" -> handleAdmin(sender, label, args);
            default -> sendHelp(sender, label);
        }
        return true;
    }

    private void sendHelp(CommandSender sender, String label) {
        msg(sender, "&6--- Поселения ---");
        msg(sender, "&e/" + label + " &7- меню поселения (или ПКМ по дереву)");
        msg(sender, "&e/" + label + " home &7- телепорт к дереву");
        msg(sender, "&e/" + label + " rewards &7- ежедневные награды");
        msg(sender, "&e/" + label + " top &7- топ поселений");
        msg(sender, "&e/" + label + " create <название> &7- создать (&f" + money(getConfig().getDouble("price")) + "&7)");
        msg(sender, "&e/" + label + " delete <название> &7- удалить своё поселение");
        msg(sender, "&e/" + label + " info [название] &7- информация");
        msg(sender, "&e/" + label + " list &7- список поселений");
        msg(sender, "&e/" + label + " add <игрок> &7- добавить участника");
        msg(sender, "&e/" + label + " kick <игрок> &7- убрать участника");
        if (sender.hasPermission("settlement.admin")) {
            msg(sender, "&c/" + label + " admin &7- настройка заданий (для админов)");
        }
    }

    private void handleMenu(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        Settlement s = findFor(p);
        if (s == null) menus.openCreate(p);
        else menus.openHub(p, s);
    }

    private void handleHome(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        Settlement s = findFor(p);
        if (s == null) {
            msg(p, "&cУ вас нет поселения.");
            return;
        }
        teleportHome(p, s);
    }

    private void handleRewards(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        Settlement s = findFor(p);
        if (s == null) {
            msg(p, "&cУ вас нет поселения.");
            return;
        }
        menus.openRewards(p, s);
    }

    private void handleTop(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        Settlement s = findFor(p);
        if (s == null) {
            msg(p, "&cУ вас нет поселения.");
            return;
        }
        menus.openTop(p, s);
    }

    private void handleCreate(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "&cЭту команду может использовать только игрок.");
            return;
        }
        if (!player.hasPermission("settlement.create")) {
            msg(player, "&cУ вас нет прав.");
            return;
        }
        if (args.length < 2) {
            promptName(player);
            return;
        }
        startCreate(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim());
    }

    /** Шаг 1: просим написать название в чат */
    public void promptName(Player p) {
        if (!p.hasPermission("settlement.create")) {
            msg(p, "&cУ вас нет прав.");
            return;
        }
        awaitingName.add(p.getUniqueId());
        msg(p, "&d✿ &fНапишите в чат название поселения &7(или &eотмена&7). Цена: &6"
                + money(getConfig().getDouble("price", 300000)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (!awaitingName.contains(p.getUniqueId())) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask(this, () -> {
            awaitingName.remove(p.getUniqueId());
            if (text.equalsIgnoreCase("отмена") || text.equalsIgnoreCase("cancel")) {
                msg(p, "&7Создание поселения отменено.");
                return;
            }
            startCreate(p, text);
        });
    }

    private String validateName(Player player, String name) {
        int maxLen = getConfig().getInt("max-name-length", 24);
        if (name.isEmpty()) return "&cВведите название.";
        if (name.length() > maxLen) return "&cСлишком длинное название (максимум " + maxLen + " символов).";
        if (!NAME_PATTERN.matcher(name).matches()) return "&cНазвание может содержать только буквы, цифры, пробел, _ и -.";
        if (settlements.containsKey(key(name))) return "&cПоселение с таким названием уже существует.";
        int maxPer = getConfig().getInt("max-per-player", 1);
        if (maxPer > 0) {
            long owned = settlements.values().stream().filter(x -> x.owner.equals(player.getUniqueId())).count();
            if (owned >= maxPer) return "&cВы уже достигли лимита поселений (" + maxPer + ").";
        }
        return null;
    }

    /** Шаг 2: название принято — открываем выбор дерева */
    private void startCreate(Player player, String name) {
        String err = validateName(player, name);
        if (err != null) {
            msg(player, err);
            return;
        }
        double price = getConfig().getDouble("price", 300000);
        if (!economy.has(player, price)) {
            msg(player, "&cНедостаточно денег. Нужно: &e" + money(price) + "&c, у вас: &e" + money(economy.getBalance(player)));
            return;
        }
        pendingCreate.put(player.getUniqueId(), name);
        msg(player, "&aНазвание принято: &e" + name + "&a. Теперь выберите дерево.");
        menus.openTreeSelect(player, null);
    }

    public void cancelCreate(Player p) {
        pendingCreate.remove(p.getUniqueId());
        awaitingName.remove(p.getUniqueId());
        msg(p, "&7Создание поселения отменено.");
    }

    /** Шаг 3: дерево выбрано — создаём поселение */
    public void finishCreate(Player player, TreeType type) {
        String name = pendingCreate.remove(player.getUniqueId());
        if (name == null) {
            msg(player, "&cСначала напишите &e/pos &cи задайте название.");
            return;
        }
        createSettlement(player, name, type);
    }

    private void createSettlement(Player player, String name, TreeType type) {
        String err = validateName(player, name);
        if (err != null) {
            msg(player, err);
            return;
        }

        Location loc = player.getLocation();
        World world = loc.getWorld();

        // дерево появляется в 3 блоках перед игроком — это центр поселения
        Vector dir = loc.getDirection();
        int sx = 0, sz = 0;
        if (Math.abs(dir.getX()) > Math.abs(dir.getZ())) sx = dir.getX() > 0 ? 1 : -1;
        else sz = dir.getZ() > 0 ? 1 : -1;
        int bx = loc.getBlockX() + sx * 3;
        int bz = loc.getBlockZ() + sz * 3;
        int by = Tree.groundY(world, bx, bz, loc.getBlockY(), 3, 6);
        if (by == Integer.MIN_VALUE) by = loc.getBlockY();

        double cx = bx + 0.5;
        double cz = bz + 0.5;
        int startSize = sizeOfLevel(1);

        Settlement c = conflict(null, world.getName(), cx, cz, startSize);
        if (c != null) {
            msg(player, "&cСлишком близко к поселению &e" + c.name + "&c. Отойдите дальше и начните заново: &e/pos");
            return;
        }

        double price = getConfig().getDouble("price", 300000);
        if (!economy.has(player, price)) {
            msg(player, "&cНедостаточно денег. Нужно: &e" + money(price) + "&c, у вас: &e" + money(economy.getBalance(player)));
            return;
        }
        EconomyResponse resp = economy.withdrawPlayer(player, price);
        if (!resp.transactionSuccess()) {
            msg(player, "&cНе удалось списать деньги: " + resp.errorMessage);
            return;
        }

        Tree.place(world, bx, by, bz, type);

        Settlement s = new Settlement(name, player.getUniqueId(), player.getName(), world.getName(), cx, by, cz);
        s.hasTree = true;
        s.treeType = type.name();
        s.nextRaid = System.currentTimeMillis() + raidIntervalMs();
        settlements.put(key(name), s);
        rebuildTreeIndex();
        saveNow();
        lastSettlement.put(player.getUniqueId(), key(name));

        msg(player, "&aПоселение &e" + name + " &aсоздано! Списано &e" + money(price)
                + "&a. Размер: &e" + startSize + "×" + startSize + "&a.");
        msg(player, "&dНажмите правой кнопкой на дерево или напишите &e/pos &dчтобы открыть меню.");
        menus.openHub(player, s);
    }

    /** Смена дерева главой (бесплатно) */
    public void changeTree(Player p, Settlement s, TreeType type) {
        if (!s.owner.equals(p.getUniqueId())) {
            msg(p, "&cМеняет дерево только глава поселения.");
            return;
        }
        if (s.tree() == type) {
            msg(p, "&7Это дерево уже выбрано.");
            return;
        }
        World w = Bukkit.getWorld(s.world);
        if (w == null) {
            msg(p, "&cМир поселения недоступен.");
            return;
        }
        Tree.remove(w, s.baseX(), s.baseY(), s.baseZ(), s.tree());
        s.treeType = type.name();
        Tree.place(w, s.baseX(), s.baseY(), s.baseZ(), type);
        rebuildTreeIndex();
        saveNow();
        msg(p, "&aДерево поселения изменено: &e" + type.title + "&a.");
    }

    private void handleDelete(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            msg(sender, "&cИспользование: /" + label + " delete <название>");
            return;
        }
        String name = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        Settlement s = settlements.get(key(name));
        if (s == null) {
            msg(sender, "&cПоселение не найдено.");
            return;
        }
        boolean isOwner = sender instanceof Player p && p.getUniqueId().equals(s.owner);
        if (!isOwner && !sender.hasPermission("settlement.admin")) {
            msg(sender, "&cВы не глава этого поселения.");
            return;
        }
        raids.stop(s);
        World tw = Bukkit.getWorld(s.world);
        if (s.hasTree && tw != null) Tree.remove(tw, s.baseX(), s.baseY(), s.baseZ(), s.tree());
        settlements.remove(key(name));
        rebuildTreeIndex();
        lastSettlement.values().removeIf(v -> v.equals(key(name)));
        saveNow();
        msg(sender, "&aПоселение &e" + s.name + " &aудалено.");
    }

    private void handleInfo(CommandSender sender, String label, String[] args) {
        Settlement s;
        if (args.length >= 2) {
            s = settlements.get(key(String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim()));
        } else if (sender instanceof Player p) {
            s = getAt(p.getLocation());
            if (s == null) s = findFor(p);
        } else {
            msg(sender, "&cИспользование: /" + label + " info <название>");
            return;
        }
        if (s == null) {
            msg(sender, "&cПоселение не найдено.");
            return;
        }
        int size = sizeOf(s);
        int[] st = questStats(s);
        msg(sender, "&6Поселение: &e" + s.name);
        msg(sender, "&6Глава: &f" + s.ownerName);
        msg(sender, "&6Уровень: &f" + s.level + "/" + maxLevel() + " &7(" + size + "×" + size + ")");
        if (s.level < maxLevel()) msg(sender, "&6Задания: &f" + st[0] + "/" + st[1]);
        msg(sender, "&6Нападение: " + raids.timerLine(s));
        msg(sender, "&6Участники: &f" + (s.members.isEmpty() ? "нет" : String.join(", ", s.members.values())));
        msg(sender, "&6Центр: &f" + (int) s.x + ", " + (int) s.y + ", " + (int) s.z + " &7(" + s.world + ")");
    }

    private void handleList(CommandSender sender) {
        if (settlements.isEmpty()) {
            msg(sender, "&7Поселений пока нет.");
            return;
        }
        msg(sender, "&6Поселения (" + settlements.size() + "):");
        for (Settlement s : settlements.values()) {
            msg(sender, "&e" + s.name + " &7- глава &f" + s.ownerName + " &7- ур. &f" + s.level
                    + " &7(" + sizeOf(s) + "×" + sizeOf(s) + ")");
        }
    }

    private void handleAdd(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        if (args.length < 2) {
            msg(p, "&cИспользование: /" + label + " add <игрок>");
            return;
        }
        Settlement s = findOwned(p);
        if (s == null) {
            msg(p, "&cУ вас нет своего поселения.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            msg(p, "&cИгрок должен быть онлайн.");
            return;
        }
        if (s.belongs(target.getUniqueId())) {
            msg(p, "&cЭтот игрок уже в поселении.");
            return;
        }
        if (s.members.size() >= getConfig().getInt("max-members", 10)) {
            msg(p, "&cДостигнут лимит участников.");
            return;
        }
        s.members.put(target.getUniqueId(), target.getName());
        saveNow();
        msg(p, "&aИгрок &e" + target.getName() + " &aдобавлен в поселение.");
        msg(target, "&aВас добавили в поселение &e" + s.name + "&a. Откройте &e/" + label + "&a.");
    }

    private void handleKick(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            msg(sender, "&cТолько для игроков.");
            return;
        }
        if (args.length < 2) {
            msg(p, "&cИспользование: /" + label + " kick <игрок>");
            return;
        }
        Settlement s = findOwned(p);
        if (s == null) {
            msg(p, "&cУ вас нет своего поселения.");
            return;
        }
        UUID found = null;
        for (Map.Entry<UUID, String> m : s.members.entrySet()) {
            if (m.getValue().equalsIgnoreCase(args[1])) found = m.getKey();
        }
        if (found == null) {
            msg(p, "&cТакого участника нет.");
            return;
        }
        s.members.remove(found);
        saveNow();
        msg(p, "&aУчастник убран из поселения.");
    }

    // ====================== админ-команды ======================

    private void handleAdmin(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("settlement.admin")) {
            msg(sender, "&cУ вас нет прав.");
            return;
        }
        if (args.length < 2) {
            adminHelp(sender, label);
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "quests" -> adminQuests(sender, args);
            case "addquest" -> adminAddQuest(sender, label, args);
            case "removequest" -> adminRemoveQuest(sender, label, args);
            case "setamount" -> adminSetAmount(sender, label, args);
            case "setlevel" -> adminSetLevel(sender, label, args);
            case "raid" -> adminRaid(sender, label, args);
            case "raidtimer" -> adminRaidTimer(sender, label, args);
            case "reload" -> {
                reloadConfig();
                loadSizes();
                rewards.reloadConfig();
                quests.load();
                msg(sender, "&aКонфиг и задания перезагружены.");
            }
            default -> adminHelp(sender, label);
        }
    }

    private void adminHelp(CommandSender sender, String label) {
        msg(sender, "&6--- Админ: задания ---");
        msg(sender, "&e/" + label + " admin quests [уровень] &7- список заданий");
        msg(sender, "&e/" + label + " admin addquest <уровень> <тип> <цель> <кол-во>");
        msg(sender, "&7  типы: BREAK, KILL, DELIVER, PAY. Для PAY: addquest <ур.> PAY <сумма>");
        msg(sender, "&7  пример: &faddquest 3 DELIVER DIAMOND 16 &7/ &faddquest 3 KILL ZOMBIE 30");
        msg(sender, "&e/" + label + " admin removequest <уровень> <номер>");
        msg(sender, "&e/" + label + " admin setamount <уровень> <номер> <кол-во>");
        msg(sender, "&e/" + label + " admin setlevel <поселение> <уровень>");
        msg(sender, "&e/" + label + " admin raid <поселение> &7- запустить нападение сейчас");
        msg(sender, "&e/" + label + " admin raidtimer <поселение> <секунды> &7- таймер до нападения");
        msg(sender, "&e/" + label + " admin reload");
        msg(sender, "&7Задания уровня N нужны для перехода с уровня N на N+1 (всего уровней: " + maxLevel() + ").");
    }

    private Integer parseLevel(CommandSender sender, String s) {
        try {
            int lvl = Integer.parseInt(s);
            if (lvl < 1 || lvl >= maxLevel()) {
                msg(sender, "&cУровень должен быть от 1 до " + (maxLevel() - 1) + ".");
                return null;
            }
            return lvl;
        } catch (NumberFormatException e) {
            msg(sender, "&cУровень должен быть числом.");
            return null;
        }
    }

    private Long parseAmount(CommandSender sender, String s) {
        try {
            long v = Long.parseLong(s);
            if (v < 1) throw new NumberFormatException();
            return v;
        } catch (NumberFormatException e) {
            msg(sender, "&cКоличество должно быть положительным числом.");
            return null;
        }
    }

    private void adminQuests(CommandSender sender, String[] args) {
        List<Integer> lvls = new ArrayList<>();
        if (args.length >= 3) {
            Integer l = parseLevel(sender, args[2]);
            if (l == null) return;
            lvls.add(l);
        } else {
            for (int i = 1; i < maxLevel(); i++) lvls.add(i);
        }
        for (int l : lvls) {
            msg(sender, "&6Уровень " + l + " → " + (l + 1) + " &7(" + sizeOfLevel(l + 1) + "×" + sizeOfLevel(l + 1) + "):");
            List<Quest> list = quests.get(l);
            if (list.isEmpty()) msg(sender, "&8  (заданий нет)");
            for (int i = 0; i < list.size(); i++) {
                Quest q = list.get(i);
                msg(sender, "&e  " + (i + 1) + ". &f" + q.type() + " " + q.target() + " ×" + q.amount());
            }
        }
    }

    private void adminAddQuest(CommandSender sender, String label, String[] args) {
        if (args.length < 5) {
            msg(sender, "&cИспользование: /" + label + " admin addquest <уровень> <тип> <цель> <кол-во>");
            return;
        }
        Integer lvl = parseLevel(sender, args[2]);
        if (lvl == null) return;
        QuestType type;
        try {
            type = QuestType.valueOf(args[3].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            msg(sender, "&cТип: BREAK, KILL, DELIVER или PAY.");
            return;
        }
        String target;
        String amountStr;
        if (type == QuestType.PAY && args.length == 5) {
            target = "-";
            amountStr = args[4];
        } else if (args.length >= 6) {
            target = args[4];
            amountStr = args[5];
        } else {
            msg(sender, "&cУкажите цель и количество.");
            return;
        }
        Long amount = parseAmount(sender, amountStr);
        if (amount == null) return;

        String err = quests.validate(type, target);
        if (err != null) {
            msg(sender, "&c" + err);
            return;
        }
        if (quests.get(lvl).size() >= QuestManager.MAX_QUESTS_PER_LEVEL) {
            msg(sender, "&cНа уровне уже максимум заданий (" + QuestManager.MAX_QUESTS_PER_LEVEL + ").");
            return;
        }
        Quest q = quests.add(lvl, type, target, amount);
        msg(sender, "&aЗадание добавлено на уровень " + lvl + ": &f" + q.type() + " " + q.target() + " ×" + q.amount());
    }

    private void adminRemoveQuest(CommandSender sender, String label, String[] args) {
        if (args.length < 4) {
            msg(sender, "&cИспользование: /" + label + " admin removequest <уровень> <номер>");
            return;
        }
        Integer lvl = parseLevel(sender, args[2]);
        if (lvl == null) return;
        Long idx = parseAmount(sender, args[3]);
        if (idx == null) return;
        Quest q = quests.remove(lvl, (int) (idx - 1));
        if (q == null) msg(sender, "&cЗадание с таким номером не найдено.");
        else msg(sender, "&aУдалено: &f" + q.type() + " " + q.target() + " ×" + q.amount());
    }

    private void adminSetAmount(CommandSender sender, String label, String[] args) {
        if (args.length < 5) {
            msg(sender, "&cИспользование: /" + label + " admin setamount <уровень> <номер> <кол-во>");
            return;
        }
        Integer lvl = parseLevel(sender, args[2]);
        if (lvl == null) return;
        Long idx = parseAmount(sender, args[3]);
        Long amount = parseAmount(sender, args[4]);
        if (idx == null || amount == null) return;
        if (quests.setAmount(lvl, (int) (idx - 1), amount)) msg(sender, "&aКоличество изменено на " + amount + ".");
        else msg(sender, "&cЗадание с таким номером не найдено.");
    }

    private void adminSetLevel(CommandSender sender, String label, String[] args) {
        if (args.length < 4) {
            msg(sender, "&cИспользование: /" + label + " admin setlevel <поселение> <уровень>");
            return;
        }
        String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length - 1));
        Settlement s = settlements.get(key(name));
        if (s == null) {
            msg(sender, "&cПоселение не найдено.");
            return;
        }
        int lvl;
        try {
            lvl = Integer.parseInt(args[args.length - 1]);
        } catch (NumberFormatException e) {
            msg(sender, "&cУровень должен быть числом.");
            return;
        }
        if (lvl < 1 || lvl > maxLevel()) {
            msg(sender, "&cУровень от 1 до " + maxLevel() + ".");
            return;
        }
        s.level = lvl;
        saveNow();
        msg(sender, "&aУровень поселения &e" + s.name + " &aустановлен: " + lvl + ".");
    }

    private void adminRaid(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            msg(sender, "&cИспользование: /" + label + " admin raid <поселение>");
            return;
        }
        Settlement s = settlements.get(key(String.join(" ", Arrays.copyOfRange(args, 2, args.length))));
        if (s == null) {
            msg(sender, "&cПоселение не найдено.");
            return;
        }
        if (raids.forceStart(s)) msg(sender, "&aНападение на &e" + s.name + " &aзапущено.");
        else msg(sender, "&cНе удалось запустить (уже идёт или мир недоступен).");
    }

    private void adminRaidTimer(CommandSender sender, String label, String[] args) {
        if (args.length < 4) {
            msg(sender, "&cИспользование: /" + label + " admin raidtimer <поселение> <секунды>");
            return;
        }
        Settlement s = settlements.get(key(String.join(" ", Arrays.copyOfRange(args, 2, args.length - 1))));
        if (s == null) {
            msg(sender, "&cПоселение не найдено.");
            return;
        }
        long sec;
        try {
            sec = Long.parseLong(args[args.length - 1]);
        } catch (NumberFormatException e) {
            msg(sender, "&cСекунды должны быть числом.");
            return;
        }
        s.nextRaid = System.currentTimeMillis() + Math.max(0, sec) * 1000L;
        s.warnedUntil = 0;
        saveNow();
        msg(sender, "&aТаймер нападения для &e" + s.name + " &aустановлен: " + sec + " сек.");
    }

    // ====================== автодополнение ======================

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("create", "menu", "home", "rewards", "top", "delete", "info", "list", "add", "kick"));
            if (sender.hasPermission("settlement.admin")) subs.add("admin");
            return filter(subs, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2) {
            switch (sub) {
                case "delete", "info" -> {
                    List<String> names = new ArrayList<>();
                    for (Settlement s : settlements.values()) names.add(s.name);
                    return filter(names, args[1]);
                }
                case "add" -> {
                    List<String> names = new ArrayList<>();
                    for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                    return filter(names, args[1]);
                }
                case "kick" -> {
                    if (sender instanceof Player p) {
                        Settlement s = findOwned(p);
                        if (s != null) return filter(new ArrayList<>(s.members.values()), args[1]);
                    }
                    return List.of();
                }
                case "admin" -> {
                    if (!sender.hasPermission("settlement.admin")) return List.of();
                    return filter(List.of("quests", "addquest", "removequest", "setamount", "setlevel", "raid", "raidtimer", "reload"), args[1]);
                }
                default -> {
                    return List.of();
                }
            }
        }

        if (sub.equals("admin") && sender.hasPermission("settlement.admin")) {
            String a = args[1].toLowerCase(Locale.ROOT);
            if (args.length == 3 && List.of("quests", "addquest", "removequest", "setamount").contains(a)) {
                List<String> lv = new ArrayList<>();
                for (int i = 1; i < maxLevel(); i++) lv.add(String.valueOf(i));
                return filter(lv, args[2]);
            }
            if (a.equals("addquest") && args.length == 4) {
                List<String> types = new ArrayList<>();
                for (QuestType t : QuestType.values()) types.add(t.name());
                return filter(types, args[3]);
            }
            if (a.equals("addquest") && args.length == 5) {
                return filter(targetSuggestions(args[3]), args[4]);
            }
            if ((a.equals("setlevel") || a.equals("raid") || a.equals("raidtimer")) && args.length == 3) {
                List<String> names = new ArrayList<>();
                for (Settlement s : settlements.values()) names.add(s.name);
                return filter(names, args[2]);
            }
        }
        return List.of();
    }

    private List<String> targetSuggestions(String typeName) {
        List<String> out = new ArrayList<>();
        QuestType type;
        try {
            type = QuestType.valueOf(typeName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return out;
        }
        switch (type) {
            case BREAK -> {
                for (Material m : Material.values()) {
                    if (!m.name().startsWith("LEGACY_") && m.isBlock()) out.add(m.name());
                }
            }
            case DELIVER -> {
                for (Material m : Material.values()) {
                    if (!m.name().startsWith("LEGACY_") && m.isItem() && !m.isAir()) out.add(m.name());
                }
            }
            case KILL -> {
                for (EntityType et : Registry.ENTITY_TYPE) out.add(et.getKey().getKey().toUpperCase(Locale.ROOT));
            }
            case PAY -> out.add("-");
        }
        return out;
    }

    private List<String> filter(List<String> options, String input) {
        String low = input.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(low)) {
                out.add(o);
                if (out.size() >= 50) break;
            }
        }
        return out;
    }
}
