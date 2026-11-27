package ru.settlement;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Хранит задания по уровням. Задания уровня N нужны, чтобы перейти с уровня N на N+1.
 * Файл plugins/SettlementPlugin/quests.yml, редактируется командами /pos admin ...
 */
public class QuestManager {

    public static final int MAX_QUESTS_PER_LEVEL = 18;

    private final SettlementPlugin plugin;
    private final File file;
    private final Map<Integer, List<Quest>> byLevel = new TreeMap<>();
    private int nextId = 1;

    public QuestManager(SettlementPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "quests.yml");
    }

    public static EntityType entityType(String name) {
        NamespacedKey k = NamespacedKey.fromString("minecraft:" + name.toLowerCase(Locale.ROOT));
        return k == null ? null : Registry.ENTITY_TYPE.get(k);
    }

    public List<Quest> get(int level) {
        List<Quest> list = byLevel.get(level);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    public Set<Integer> levels() {
        return byLevel.keySet();
    }

    public Quest add(int level, QuestType type, String target, long amount) {
        Quest q = new Quest("q" + (nextId++), type, normalize(type, target), amount);
        byLevel.computeIfAbsent(level, k -> new ArrayList<>()).add(q);
        save();
        return q;
    }

    public Quest remove(int level, int index) {
        List<Quest> list = byLevel.get(level);
        if (list == null || index < 0 || index >= list.size()) return null;
        Quest q = list.remove(index);
        save();
        return q;
    }

    public boolean setAmount(int level, int index, long amount) {
        List<Quest> list = byLevel.get(level);
        if (list == null || index < 0 || index >= list.size()) return false;
        Quest old = list.get(index);
        list.set(index, new Quest(old.id(), old.type(), old.target(), amount));
        save();
        return true;
    }

    public static String normalize(QuestType type, String target) {
        if (type == QuestType.PAY) return "-";
        return target.toUpperCase(Locale.ROOT);
    }

    /** Возвращает текст ошибки или null, если всё корректно */
    public String validate(QuestType type, String target) {
        switch (type) {
            case BREAK -> {
                Material m = Material.matchMaterial(target);
                if (m == null || !m.isBlock()) return "Блок '" + target + "' не найден.";
            }
            case DELIVER -> {
                Material m = Material.matchMaterial(target);
                if (m == null || !m.isItem() || m.isAir()) return "Предмет '" + target + "' не найден.";
            }
            case KILL -> {
                EntityType et = entityType(target);
                if (et == null) return "Моб '" + target + "' не найден.";
                Class<?> c = et.getEntityClass();
                if (c == null || !LivingEntity.class.isAssignableFrom(c)) return "'" + target + "' нельзя убить.";
            }
            case PAY -> {
            }
        }
        return null;
    }

    // ---------- файл ----------

    public void load() {
        byLevel.clear();
        if (!file.exists()) {
            createDefaults();
            save();
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        nextId = yml.getInt("next-id", 1);
        ConfigurationSection levels = yml.getConfigurationSection("levels");
        if (levels == null) return;
        for (String k : levels.getKeys(false)) {
            int level;
            try {
                level = Integer.parseInt(k);
            } catch (NumberFormatException e) {
                continue;
            }
            List<Quest> list = new ArrayList<>();
            for (Map<?, ?> m : levels.getMapList(k)) {
                try {
                    String id = String.valueOf(m.get("id"));
                    QuestType type = QuestType.valueOf(String.valueOf(m.get("type")).toUpperCase(Locale.ROOT));
                    String target = String.valueOf(m.get("target")).toUpperCase(Locale.ROOT);
                    long amount = ((Number) m.get("amount")).longValue();
                    list.add(new Quest(id, type, target, amount));
                } catch (Exception ex) {
                    plugin.getLogger().warning("Некорректное задание в quests.yml (уровень " + k + "): " + m);
                }
            }
            byLevel.put(level, list);
        }
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("next-id", nextId);
        for (Map.Entry<Integer, List<Quest>> e : byLevel.entrySet()) {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Quest q : e.getValue()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", q.id());
                m.put("type", q.type().name());
                m.put("target", q.target());
                m.put("amount", q.amount());
                out.add(m);
            }
            yml.set("levels." + e.getKey(), out);
        }
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Не удалось сохранить quests.yml: " + ex.getMessage());
        }
    }

    private void def(int level, QuestType type, String target, long amount) {
        byLevel.computeIfAbsent(level, k -> new ArrayList<>())
                .add(new Quest("q" + (nextId++), type, normalize(type, target), amount));
    }

    private void createDefaults() {
        // 1 -> 2 (20x20)
        def(1, QuestType.BREAK, "OAK_LOG", 64);
        def(1, QuestType.DELIVER, "COBBLESTONE", 128);
        def(1, QuestType.KILL, "ZOMBIE", 10);
        // 2 -> 3 (40x40)
        def(2, QuestType.DELIVER, "IRON_INGOT", 32);
        def(2, QuestType.KILL, "SKELETON", 20);
        def(2, QuestType.PAY, "-", 50000);
        // 3 -> 4 (80x80)
        def(3, QuestType.DELIVER, "BREAD", 64);
        def(3, QuestType.DELIVER, "GOLD_INGOT", 32);
        def(3, QuestType.KILL, "CREEPER", 15);
        def(3, QuestType.PAY, "-", 100000);
        // 4 -> 5 (100x100)
        def(4, QuestType.DELIVER, "DIAMOND", 16);
        def(4, QuestType.BREAK, "COAL_ORE", 100);
        def(4, QuestType.KILL, "SPIDER", 40);
        def(4, QuestType.PAY, "-", 200000);
        // 5 -> 6 (140x140)
        def(5, QuestType.DELIVER, "EMERALD", 32);
        def(5, QuestType.DELIVER, "GLASS", 256);
        def(5, QuestType.KILL, "ENDERMAN", 20);
        def(5, QuestType.PAY, "-", 400000);
        // 6 -> 7 (180x180)
        def(6, QuestType.DELIVER, "NETHERITE_SCRAP", 8);
        def(6, QuestType.DELIVER, "QUARTZ", 128);
        def(6, QuestType.KILL, "BLAZE", 30);
        def(6, QuestType.PAY, "-", 700000);
        // 7 -> 8 (200x200)
        def(7, QuestType.DELIVER, "DIAMOND_BLOCK", 8);
        def(7, QuestType.KILL, "WITHER_SKELETON", 20);
        def(7, QuestType.PAY, "-", 1000000);
        // 8 -> 9 (250x250)
        def(8, QuestType.DELIVER, "NETHER_STAR", 2);
        def(8, QuestType.KILL, "WITHER", 2);
        def(8, QuestType.PAY, "-", 2000000);
    }
}
