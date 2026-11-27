package ru.settlement;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Меню поселения. У каждого меню свой единый цвет фона:
 * главное — фиолетовый, квесты — оранжевый, награды — жёлтый, участники — голубой,
 * топ — бирюзовый, выбор дерева — салатовый, создание — розовый.
 */
public class Menus {

    public enum Type {HUB, TREE, QUESTS, REWARDS, MEMBERS, TOP, CREATE, TREE_SELECT}

    public static class MenuHolder implements InventoryHolder {
        public final String key;
        public final Type type;
        public final int level;
        private Inventory inv;

        public MenuHolder(String key, Type type, int level) {
            this.key = key;
            this.type = type;
            this.level = level;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    /** Нежный сиреневый */
    private static final TextColor LILAC = TextColor.color(0xC9A7EB);

    private static final Material BG_HUB = Material.PURPLE_STAINED_GLASS_PANE;
    private static final Material BG_QUESTS = Material.ORANGE_STAINED_GLASS_PANE;
    private static final Material BG_REWARDS = Material.YELLOW_STAINED_GLASS_PANE;
    private static final Material BG_MEMBERS = Material.LIGHT_BLUE_STAINED_GLASS_PANE;
    private static final Material BG_TOP = Material.CYAN_STAINED_GLASS_PANE;
    private static final Material BG_TREE = Material.LIME_STAINED_GLASS_PANE;
    private static final Material BG_CREATE = Material.PINK_STAINED_GLASS_PANE;

    // главное меню (45 слотов)
    private static final int H_BANNER = 4,
            H_QUESTS = 10, H_REWARDS = 12, H_RAID = 14, H_UPGRADE = 16,
            H_MEMBERS = 28, H_TREE = 30, H_HOME = 32, H_TOP = 34, H_CLOSE = 40;
    // дерево квестов и задания (27 слотов)
    private static final int NODE_START = 9, ACTION_SLOT = 22;
    // награды (36 слотов)
    private static final int R_COINS = 10, R_STREAK = 20, R_CLAIM = 22, R_CLAIMED = 24;
    // выбор дерева (36 слотов)
    private static final int[] TREE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
    // меню создания (27 слотов)
    private static final int C_BUTTON = 13, C_CLOSE = 22;

    private final SettlementPlugin plugin;

    public Menus(SettlementPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------- помощники ----------

    private static Component t(String legacy) {
        return LEGACY.deserialize(legacy).decoration(TextDecoration.ITALIC, false);
    }

    private static List<Component> lore(String... lines) {
        List<Component> out = new ArrayList<>();
        for (String l : lines) out.add(t(l));
        return out;
    }

    private static ItemStack item(Material m, Component name, List<Component> lore, boolean glow) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        if (lore != null && !lore.isEmpty()) meta.lore(lore);
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    private static ItemStack head(UUID id, Component name, List<Component> lore) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) it.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(id));
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        if (lore != null && !lore.isEmpty()) meta.lore(lore);
        it.setItemMeta(meta);
        return it;
    }

    private static Component title(String text) {
        return Component.text("✿ ", LILAC)
                .append(Component.text(text, LILAC, TextDecoration.BOLD))
                .append(Component.text(" ✿", LILAC));
    }

    /** Весь фон одним цветом */
    private static void fill(Inventory inv, Material bg) {
        ItemStack pane = new ItemStack(bg);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.space());
        pane.setItemMeta(meta);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane);
    }

    /** Кнопка «Назад» всегда в левом нижнем углу */
    private static int backSlot(Inventory inv) {
        return (inv.getSize() / 9 - 1) * 9;
    }

    private static ItemStack backItem() {
        return item(Material.ARROW, t("&e&l← НАЗАД"), null, false);
    }

    private String money(double v) {
        return plugin.money(v);
    }

    // ---------- создание поселения ----------

    public void openCreate(Player p) {
        MenuHolder h = new MenuHolder("", Type.CREATE, 0);
        Inventory inv = Bukkit.createInventory(h, 27, title("Vanilika Poselenie"));
        h.inv = inv;
        fill(inv, BG_CREATE);
        double price = plugin.getConfig().getDouble("price", 300000);
        inv.setItem(C_BUTTON, item(Material.OAK_SAPLING, t("&a&lСОЗДАТЬ ПОСЕЛЕНИЕ"), lore(
                "&7Цена: &6" + money(price),
                "",
                "&7Вы получите: своё дерево-центр,",
                "&7территорию, квесты и награды",
                "",
                "&aНажмите, затем напишите название в чат"
        ), true));
        inv.setItem(C_CLOSE, item(Material.BARRIER, t("&c&lЗАКРЫТЬ"), null, false));
        p.openInventory(inv);
    }

    // ---------- выбор дерева ----------

    /** settlement == null — выбор при создании, иначе — смена дерева главой */
    public void openTreeSelect(Player p, Settlement s) {
        String key = s == null ? "" : SettlementPlugin.key(s.name);
        MenuHolder h = new MenuHolder(key, Type.TREE_SELECT, 0);
        Inventory inv = Bukkit.createInventory(h, 36, title("Выберите дерево"));
        h.inv = inv;
        fill(inv, BG_TREE);

        inv.setItem(4, item(Material.OAK_LOG, t("&a&lДЕРЕВО ПОСЕЛЕНИЯ"), lore(
                s == null ? "&7Оно вырастет в центре поселения" : "&7Смена дерева бесплатна (только глава)",
                "&7Его нельзя сломать"
        ), false));

        TreeType[] types = TreeType.values();
        for (int i = 0; i < types.length && i < TREE_SLOTS.length; i++) {
            TreeType tt = types[i];
            boolean current = s != null && s.tree() == tt;
            inv.setItem(TREE_SLOTS[i], item(tt.icon, t("&a&l" + tt.title), lore(
                    current ? "&a✔ Сейчас выбрано" : "&7Нажмите, чтобы выбрать"
            ), current));
        }
        inv.setItem(backSlot(inv), backItem());
        p.openInventory(inv);
    }

    // ---------- главное меню (клик по дереву / /pos) ----------

    public void openHub(Player p, Settlement s) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.HUB, 0);
        Inventory inv = Bukkit.createInventory(h, 45, title("Vanilika Poselenie"));
        h.inv = inv;
        renderHub(inv, p, s);
        p.openInventory(inv);
    }

    private String auraText(Settlement s) {
        var cfg = plugin.getConfig();
        if (!cfg.getBoolean("aura.enabled", true)) return "нет";
        List<String> list = new ArrayList<>();
        int a = cfg.getInt("aura.regeneration-level", 2);
        if (a > 0 && s.level >= a) list.add("регенерация");
        a = cfg.getInt("aura.haste-level", 4);
        if (a > 0 && s.level >= a) list.add("быстрое копание");
        a = cfg.getInt("aura.speed-level", 6);
        if (a > 0 && s.level >= a) list.add("скорость");
        a = cfg.getInt("aura.resistance-level", 8);
        if (a > 0 && s.level >= a) list.add("защита");
        return list.isEmpty() ? "нет" : String.join(", ", list);
    }

    private void renderHub(Inventory inv, Player viewer, Settlement s) {
        fill(inv, BG_HUB);
        int size = plugin.sizeOf(s);
        int max = plugin.maxLevel();
        int[] st = plugin.questStats(s);

        inv.setItem(H_BANNER, item(s.tree().icon, t("&d✿ &f&l" + s.name + " &d✿"), lore(
                "&7Глава: &f" + s.ownerName,
                "&7Уровень: &f" + s.level + "&7/&f" + max + " &7(" + size + "×" + size + ")",
                "&7Участников: &f" + s.members.size(),
                "&7Отбито нападений: &f" + s.raidsWon,
                "&7Бонусы на территории: &f" + auraText(s)
        ), true));

        inv.setItem(H_QUESTS, item(Material.WRITABLE_BOOK, t("&e&lКВЕСТЫ"), lore(
                s.level >= max ? "&7Все уровни пройдены" : "&7Выполнено: &f" + st[0] + "&7/&f" + st[1],
                "&aНажмите, чтобы открыть"
        ), false));

        boolean canClaim = plugin.rewards().canClaim(viewer.getUniqueId());
        inv.setItem(H_REWARDS, item(canClaim ? Material.ENDER_CHEST : Material.CHEST, t("&6&lНАГРАДЫ"), lore(
                canClaim ? "&a● Награда готова!" : "&7Следующая через: &f" + RaidManager.fmt(plugin.rewards().millisUntilReset()),
                "&aНажмите, чтобы открыть"
        ), canClaim));

        inv.setItem(H_RAID, raidItem(s));
        inv.setItem(H_UPGRADE, actionItem(s));

        List<Component> ml = new ArrayList<>();
        ml.add(t("&7Всего: &f" + (1 + s.members.size())));
        ml.add(t("&aНажмите, чтобы посмотреть"));
        inv.setItem(H_MEMBERS, head(s.owner, t("&b&lУЧАСТНИКИ"), ml));

        inv.setItem(H_TREE, item(s.tree().icon, t("&d&lДЕРЕВО"), lore(
                "&7Сейчас: &f" + s.tree().title,
                "&aНажмите, чтобы сменить &8(только глава)"
        ), false));

        inv.setItem(H_HOME, item(Material.ENDER_PEARL, t("&5&lТЕЛЕПОРТ"), lore(
                "&7К дереву поселения",
                "&aНажмите, чтобы телепортироваться"
        ), false));

        inv.setItem(H_TOP, item(Material.TOTEM_OF_UNDYING, t("&6&lТОП"), lore(
                "&7Лучшие поселения сервера",
                "&aНажмите, чтобы открыть"
        ), false));

        inv.setItem(H_CLOSE, item(Material.BARRIER, t("&c&lЗАКРЫТЬ"), null, false));
    }

    private ItemStack raidItem(Settlement s) {
        boolean active = plugin.raids().isActive(s);
        double reward = plugin.getConfig().getDouble("raid.reward", 50000);
        return item(Material.ZOMBIE_HEAD, t("&c&lНАПАДЕНИЕ"), lore(
                plugin.raids().timerLine(s),
                "&7Победа: &6+" + money(reward) + " &7каждому бойцу"
        ), active);
    }

    private ItemStack actionItem(Settlement s) {
        int max = plugin.maxLevel();
        if (s.level >= max) {
            return item(Material.DIAMOND, t("&b&lМАКСИМУМ"), lore("&7Поселение полностью развито!"), true);
        }
        int[] st = plugin.questStats(s);
        if (st[0] == st[1]) {
            int next = plugin.sizeOfLevel(s.level + 1);
            return item(Material.NETHER_STAR, t("&a&lУЛУЧШИТЬ"),
                    lore("&7Новый размер: &f" + next + "×" + next, "&aНажмите (только глава)"), true);
        }
        return item(Material.CLOCK, t("&e&lУЛУЧШЕНИЕ"),
                lore("&7Сначала выполните квесты: &f" + st[0] + "&7/&f" + st[1]), false);
    }

    // ---------- дерево квестов ----------

    public void openTree(Player p, Settlement s) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.TREE, 0);
        Inventory inv = Bukkit.createInventory(h, 27, title("Квесты поселения"));
        h.inv = inv;
        renderTree(inv, s);
        p.openInventory(inv);
    }

    private void renderTree(Inventory inv, Settlement s) {
        fill(inv, BG_QUESTS);
        int max = plugin.maxLevel();
        int size = plugin.sizeOf(s);

        inv.setItem(4, item(Material.BOOK, t("&e&lУРОВНИ ПОСЕЛЕНИЯ"), lore(
                "&7Сейчас: &f" + s.level + " уровень &7(" + size + "×" + size + ")",
                "&7Нажмите на уровень, чтобы увидеть задания"
        ), false));

        for (int i = 0; i < max; i++) {
            int lvl = i + 1;
            int sz = plugin.sizeOfLevel(lvl);
            Material mat;
            String color;
            String state;
            boolean current = lvl == s.level;
            if (lvl < s.level) {
                mat = Material.LIME_STAINED_GLASS_PANE;
                color = "&a";
                state = "&aПройден";
            } else if (current) {
                mat = lvl == max ? Material.GOLD_BLOCK : s.tree().icon;
                color = "&e";
                state = "&eСейчас здесь";
            } else {
                mat = Material.GRAY_STAINED_GLASS_PANE;
                color = "&8";
                state = "&8Закрыто";
            }
            inv.setItem(NODE_START + i, item(mat, t(color + "&lУровень " + lvl),
                    lore("&7Размер: &f" + sz + "×" + sz, state), current));
        }

        inv.setItem(backSlot(inv), backItem());
        inv.setItem(ACTION_SLOT, actionItem(s));
    }

    // ---------- задания уровня ----------

    public void openQuests(Player p, Settlement s, int level) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.QUESTS, level);
        Inventory inv = Bukkit.createInventory(h, 27, title("Уровень " + level + " → " + (level + 1)));
        h.inv = inv;
        renderQuests(inv, s, level);
        p.openInventory(inv);
    }

    private void renderQuests(Inventory inv, Settlement s, int level) {
        fill(inv, BG_QUESTS);
        List<Quest> list = plugin.quests().get(level);
        boolean active = level == s.level;

        for (int i = 0; i < list.size() && i < QuestManager.MAX_QUESTS_PER_LEVEL; i++) {
            Quest q = list.get(i);
            long cur = Math.min(q.amount(), s.progress.getOrDefault(q.id(), 0L));
            boolean done = cur >= q.amount();

            Component name = Component.text(done ? "✔ " : "")
                    .append(plugin.describe(q))
                    .color(done ? NamedTextColor.GREEN : NamedTextColor.YELLOW);

            int filled = (int) (cur * 10 / Math.max(1, q.amount()));
            List<Component> l = new ArrayList<>();
            l.add(t("&7Прогресс: &f" + cur + "&7/&f" + q.amount()));
            l.add(t("&a" + "█".repeat(filled) + "&7" + "█".repeat(10 - filled)));
            if (done) {
                l.add(t("&aВыполнено"));
            } else if (!active) {
                l.add(t("&8Недоступно"));
            } else {
                switch (q.type()) {
                    case DELIVER -> l.add(t("&eНажмите — сдать предметы"));
                    case PAY -> l.add(t("&eНажмите — внести деньги"));
                    default -> l.add(t("&7Считается автоматически"));
                }
            }
            inv.setItem(i, item(icon(q), name, l, done));
        }

        inv.setItem(backSlot(inv), backItem());
        if (active) inv.setItem(ACTION_SLOT, actionItem(s));
    }

    private Material icon(Quest q) {
        switch (q.type()) {
            case BREAK -> {
                Material m = Material.matchMaterial(q.target());
                return (m != null && m.isItem() && !m.isAir()) ? m : Material.IRON_PICKAXE;
            }
            case DELIVER -> {
                Material m = Material.matchMaterial(q.target());
                return (m != null && m.isItem() && !m.isAir()) ? m : Material.CHEST;
            }
            case KILL -> {
                Material egg = Material.matchMaterial(q.target() + "_SPAWN_EGG");
                return egg != null ? egg : Material.IRON_SWORD;
            }
            default -> {
                return Material.GOLD_INGOT;
            }
        }
    }

    // ---------- награды ----------

    public void openRewards(Player p, Settlement s) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.REWARDS, 0);
        Inventory inv = Bukkit.createInventory(h, 36, title("Награды поселения"));
        h.inv = inv;
        renderRewards(inv, p, s);
        p.openInventory(inv);
    }

    private void renderRewards(Inventory inv, Player viewer, Settlement s) {
        fill(inv, BG_REWARDS);
        RewardManager rm = plugin.rewards();
        UUID id = viewer.getUniqueId();
        int streak = rm.previewStreak(id);
        boolean weekly = rm.isWeekly(streak);

        inv.setItem(4, item(Material.CHEST, t("&6&lЕЖЕДНЕВНАЯ НАГРАДА"), lore(
                "&7Забирает каждый участник поселения",
                "&7У всех одинаковая"
        ), false));

        inv.setItem(R_COINS, item(Material.GOLD_INGOT, t("&6&lМОНЕТЫ: &f" + money(rm.coins(s, streak))), lore(
                "&7Бонус за серию дней: &a+" + rm.bonusPercent(streak) + "%",
                weekly ? "&6Недельный бонус активен!" : "&8Каждый 7-й день награда больше"
        ), weekly));

        List<ItemStack> items = rm.items(s, streak);
        int[] slots = {12, 13, 14, 15, 16};
        for (int i = 0; i < slots.length && i < items.size(); i++) {
            ItemStack it = items.get(i).clone();
            ItemMeta meta = it.getItemMeta();
            meta.lore(lore("&7Входит в награду"));
            it.setItemMeta(meta);
            inv.setItem(slots[i], it);
        }

        inv.setItem(R_STREAK, item(Material.EXPERIENCE_BOTTLE, t("&d&lСЕРИЯ: &f" + streak + " дн."), lore(
                "&7Заходите каждый день —",
                "&7награда растёт"
        ), false));

        inv.setItem(R_CLAIM, claimItem(viewer));

        List<Component> cl = new ArrayList<>();
        int claimed = 0;
        int total = 1 + s.members.size();
        boolean ownerClaimed = rm.claimedToday(s.owner);
        if (ownerClaimed) claimed++;
        cl.add(t((ownerClaimed ? "&a✔ " : "&c✘ ") + "&f" + s.ownerName + " &7(глава)"));
        for (var e : s.members.entrySet()) {
            boolean c = rm.claimedToday(e.getKey());
            if (c) claimed++;
            cl.add(t((c ? "&a✔ " : "&c✘ ") + "&f" + e.getValue()));
        }
        inv.setItem(R_CLAIMED, item(Material.PLAYER_HEAD, t("&b&lЗАБРАЛИ СЕГОДНЯ: &f" + claimed + "&7/&f" + total), cl, false));

        inv.setItem(backSlot(inv), backItem());
    }

    private ItemStack claimItem(Player viewer) {
        RewardManager rm = plugin.rewards();
        if (rm.canClaim(viewer.getUniqueId())) {
            return item(Material.EMERALD_BLOCK, t("&a&l✔ ЗАБРАТЬ НАГРАДУ"),
                    lore("&7Нажмите, чтобы получить"), true);
        }
        return item(Material.RED_CONCRETE, t("&c&lУЖЕ ПОЛУЧЕНО"),
                lore("&7Следующая через: &f" + RaidManager.fmt(rm.millisUntilReset())), false);
    }

    // ---------- участники ----------

    public void openMembers(Player p, Settlement s) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.MEMBERS, 0);
        Inventory inv = Bukkit.createInventory(h, 36, title("Участники"));
        h.inv = inv;
        fill(inv, BG_MEMBERS);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        int i = 0;
        inv.setItem(slots[i++], head(s.owner, t("&6&l" + s.ownerName), lore("&7Глава поселения")));
        for (var e : s.members.entrySet()) {
            if (i >= slots.length) break;
            inv.setItem(slots[i++], head(e.getKey(), t("&f" + e.getValue()), lore("&7Участник")));
        }
        inv.setItem(backSlot(inv), backItem());
        p.openInventory(inv);
    }

    // ---------- топ ----------

    public void openTop(Player p, Settlement s) {
        MenuHolder h = new MenuHolder(SettlementPlugin.key(s.name), Type.TOP, 0);
        Inventory inv = Bukkit.createInventory(h, 36, title("Топ поселений"));
        h.inv = inv;
        fill(inv, BG_TOP);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21};
        List<Settlement> top = plugin.top(slots.length);
        for (int i = 0; i < top.size(); i++) {
            Settlement o = top.get(i);
            int sz = plugin.sizeOf(o);
            boolean mine = o == s;
            Material m = i == 0 ? Material.GOLD_BLOCK : i == 1 ? Material.IRON_BLOCK : i == 2 ? Material.COPPER_BLOCK : o.tree().icon;
            inv.setItem(slots[i], item(m, t((mine ? "&d" : "&e") + "&l#" + (i + 1) + " &f" + o.name), lore(
                    "&7Глава: &f" + o.ownerName,
                    "&7Уровень: &f" + o.level + " &7(" + sz + "×" + sz + ")",
                    "&7Отбито нападений: &f" + o.raidsWon,
                    mine ? "&dЭто ваше поселение" : ""
            ), mine));
        }
        inv.setItem(backSlot(inv), backItem());
        p.openInventory(inv);
    }

    // ---------- обновление таймеров в открытых меню ----------

    public void refreshTimers() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Inventory top = p.getOpenInventory().getTopInventory();
            if (!(top.getHolder(false) instanceof MenuHolder h)) continue;
            Settlement s = plugin.getSettlement(h.key);
            if (s == null) continue;
            if (h.type == Type.HUB) {
                top.setItem(H_RAID, raidItem(s));
            } else if (h.type == Type.REWARDS) {
                top.setItem(R_CLAIM, claimItem(p));
            }
        }
    }

    // ---------- клики ----------

    public void handleClick(Player p, MenuHolder h, int slot) {
        // меню без поселения
        if (h.type == Type.CREATE) {
            if (slot == C_BUTTON) {
                p.closeInventory();
                plugin.promptName(p);
            } else if (slot == C_CLOSE) {
                p.closeInventory();
            }
            return;
        }
        if (h.type == Type.TREE_SELECT && h.key.isEmpty()) {
            if (slot == backSlot(h.inv)) {
                p.closeInventory();
                plugin.cancelCreate(p);
                return;
            }
            TreeType chosen = treeBySlot(slot);
            if (chosen != null) {
                p.closeInventory();
                plugin.finishCreate(p, chosen);
            }
            return;
        }

        Settlement s = plugin.getSettlement(h.key);
        if (s == null || !s.belongs(p.getUniqueId())) {
            p.closeInventory();
            return;
        }

        switch (h.type) {
            case HUB -> {
                switch (slot) {
                    case H_QUESTS -> openTree(p, s);
                    case H_REWARDS -> openRewards(p, s);
                    case H_UPGRADE -> {
                        plugin.tryUpgrade(p, s);
                        renderHub(h.inv, p, s);
                    }
                    case H_MEMBERS -> openMembers(p, s);
                    case H_TREE -> {
                        if (s.owner.equals(p.getUniqueId())) openTreeSelect(p, s);
                        else plugin.msg(p, "&cМеняет дерево только глава поселения.");
                    }
                    case H_HOME -> {
                        p.closeInventory();
                        plugin.teleportHome(p, s);
                    }
                    case H_TOP -> openTop(p, s);
                    case H_CLOSE -> p.closeInventory();
                    default -> {
                    }
                }
            }
            case TREE_SELECT -> {
                if (slot == backSlot(h.inv)) {
                    openHub(p, s);
                    return;
                }
                TreeType chosen = treeBySlot(slot);
                if (chosen != null) {
                    plugin.changeTree(p, s, chosen);
                    openHub(p, s);
                }
            }
            case TREE -> {
                int max = plugin.maxLevel();
                if (slot == backSlot(h.inv)) {
                    openHub(p, s);
                } else if (slot >= NODE_START && slot < NODE_START + max) {
                    int lvl = slot - NODE_START + 1;
                    if (lvl >= max) plugin.msg(p, "&7Это максимальный уровень, заданий нет.");
                    else openQuests(p, s, lvl);
                } else if (slot == ACTION_SLOT) {
                    plugin.tryUpgrade(p, s);
                    renderTree(h.inv, s);
                }
            }
            case QUESTS -> {
                if (slot == backSlot(h.inv)) {
                    openTree(p, s);
                    return;
                }
                if (h.level != s.level) return;
                if (slot == ACTION_SLOT) {
                    int before = s.level;
                    plugin.tryUpgrade(p, s);
                    if (s.level != before) openTree(p, s);
                    else renderQuests(h.inv, s, h.level);
                    return;
                }
                List<Quest> list = plugin.quests().get(h.level);
                if (slot >= 0 && slot < list.size() && slot < QuestManager.MAX_QUESTS_PER_LEVEL) {
                    Quest q = list.get(slot);
                    switch (q.type()) {
                        case DELIVER -> plugin.deliver(p, s, q);
                        case PAY -> plugin.pay(p, s, q);
                        default -> {
                        }
                    }
                    renderQuests(h.inv, s, h.level);
                }
            }
            case REWARDS -> {
                if (slot == backSlot(h.inv)) {
                    openHub(p, s);
                } else if (slot == R_CLAIM) {
                    plugin.rewards().claim(p, s);
                    renderRewards(h.inv, p, s);
                }
            }
            case MEMBERS, TOP -> {
                if (slot == backSlot(h.inv)) openHub(p, s);
            }
            default -> {
            }
        }
    }

    private TreeType treeBySlot(int slot) {
        TreeType[] types = TreeType.values();
        for (int i = 0; i < TREE_SLOTS.length && i < types.length; i++) {
            if (TREE_SLOTS[i] == slot) return types[i];
        }
        return null;
    }
}
