package ru.settlement;

import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Ежедневные награды. Каждый игрок поселения (глава и участники) забирает свою такую же награду раз в день.
 * Серия дней подряд даёт бонус к монетам, каждый 7-й день — x2.
 */
public class RewardManager {

    public record RewardItem(Material material, int amount, int minLevel) {
    }

    public static class PlayerData {
        public long lastClaimDay = -1;
        public int streak = 0;
    }

    private static final List<String> DEFAULT_ITEMS = List.of(
            "BREAD:16:1", "IRON_INGOT:8:1", "GOLD_INGOT:4:3",
            "DIAMOND:2:5", "EMERALD:4:5", "NETHERITE_SCRAP:1:7");

    private final SettlementPlugin plugin;
    private final Map<UUID, PlayerData> data = new HashMap<>();
    private final List<RewardItem> items = new ArrayList<>();
    private ZoneId zone = ZoneId.systemDefault();

    public RewardManager(SettlementPlugin plugin) {
        this.plugin = plugin;
    }

    public void reloadConfig() {
        FileConfiguration cfg = plugin.getConfig();
        String tz = cfg.getString("rewards.timezone", "");
        try {
            zone = (tz == null || tz.isBlank()) ? ZoneId.systemDefault() : ZoneId.of(tz);
        } catch (Exception e) {
            plugin.getLogger().warning("Неверный часовой пояс rewards.timezone: " + tz);
            zone = ZoneId.systemDefault();
        }
        items.clear();
        List<String> raw = cfg.isSet("rewards.items") ? cfg.getStringList("rewards.items") : DEFAULT_ITEMS;
        for (String line : raw) {
            try {
                String[] p = line.split(":");
                Material m = Material.matchMaterial(p[0].trim());
                int amount = Integer.parseInt(p[1].trim());
                int min = p.length > 2 ? Integer.parseInt(p[2].trim()) : 1;
                if (m == null || !m.isItem() || m.isAir() || amount < 1) throw new IllegalArgumentException();
                items.add(new RewardItem(m, amount, min));
            } catch (Exception e) {
                plugin.getLogger().warning("Неверная строка в rewards.items: " + line);
            }
        }
    }

    // ---------- время ----------

    public long today() {
        return LocalDate.now(zone).toEpochDay();
    }

    public long millisUntilReset() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(zone);
        return Duration.between(now, next).toMillis();
    }

    // ---------- состояние игрока ----------

    private PlayerData get(UUID id) {
        return data.computeIfAbsent(id, k -> new PlayerData());
    }

    public boolean canClaim(UUID id) {
        return get(id).lastClaimDay != today();
    }

    public boolean claimedToday(UUID id) {
        return get(id).lastClaimDay == today();
    }

    /** Серия, которая будет, если забрать награду сейчас (для показа в меню) */
    public int previewStreak(UUID id) {
        PlayerData d = get(id);
        long today = today();
        if (d.lastClaimDay == today) return d.streak;
        if (d.lastClaimDay == today - 1) return d.streak + 1;
        return 1;
    }

    /** Текущая серия (0, если прервана) */
    public int currentStreak(UUID id) {
        PlayerData d = get(id);
        return d.lastClaimDay >= today() - 1 ? d.streak : 0;
    }

    public boolean isWeekly(int streak) {
        return streak > 0 && streak % 7 == 0;
    }

    // ---------- расчёт награды ----------

    public long coins(Settlement s, int streak) {
        FileConfiguration cfg = plugin.getConfig();
        double base = cfg.getDouble("rewards.coins-base", 5000)
                + (s.level - 1) * cfg.getDouble("rewards.coins-per-level", 2500);
        int days = Math.max(0, Math.min(streak - 1, cfg.getInt("rewards.streak-bonus-max-days", 10)));
        double mult = 1.0 + days * cfg.getDouble("rewards.streak-bonus-percent", 5) / 100.0;
        if (isWeekly(streak)) mult *= cfg.getDouble("rewards.weekly-multiplier", 2.0);
        return Math.round(base * mult);
    }

    public int bonusPercent(int streak) {
        FileConfiguration cfg = plugin.getConfig();
        int days = Math.max(0, Math.min(streak - 1, cfg.getInt("rewards.streak-bonus-max-days", 10)));
        return (int) Math.round(days * cfg.getDouble("rewards.streak-bonus-percent", 5));
    }

    public List<ItemStack> items(Settlement s, int streak) {
        double mult = isWeekly(streak) ? plugin.getConfig().getDouble("rewards.weekly-multiplier", 2.0) : 1.0;
        List<ItemStack> out = new ArrayList<>();
        for (RewardItem ri : items) {
            if (s.level < ri.minLevel()) continue;
            int amount = (int) Math.max(1, Math.round(ri.amount() * mult));
            out.add(new ItemStack(ri.material(), amount));
        }
        return out;
    }

    // ---------- выдача ----------

    public boolean claim(Player p, Settlement s) {
        if (!s.belongs(p.getUniqueId())) {
            plugin.msg(p, "&cВы не состоите в этом поселении.");
            return false;
        }
        if (!canClaim(p.getUniqueId())) {
            plugin.msg(p, "&cВы уже забрали награду сегодня. Следующая через &f"
                    + RaidManager.fmt(millisUntilReset()) + "&c.");
            return false;
        }
        int streak = previewStreak(p.getUniqueId());
        long coins = coins(s, streak);
        List<ItemStack> list = items(s, streak);

        EconomyResponse r = plugin.economy().depositPlayer(p, coins);
        if (!r.transactionSuccess()) {
            plugin.msg(p, "&cНе удалось выдать монеты: " + r.errorMessage);
            return false;
        }
        for (ItemStack it : list) give(p, it);

        PlayerData d = get(p.getUniqueId());
        d.lastClaimDay = today();
        d.streak = streak;
        plugin.saveNow();

        plugin.msg(p, "&a✔ Награда поселения получена: &6" + plugin.money(coins)
                + (list.isEmpty() ? "" : " &aи предметы"));
        plugin.msg(p, "&dСерия дней: &f" + streak + (isWeekly(streak) ? " &6(недельный бонус ×"
                + plugin.getConfig().getDouble("rewards.weekly-multiplier", 2.0) + "!)" : "")
                + " &7— заходите завтра, чтобы не потерять серию");
        return true;
    }

    private void give(Player p, ItemStack stack) {
        int left = stack.getAmount();
        int max = stack.getMaxStackSize();
        while (left > 0) {
            ItemStack part = stack.clone();
            part.setAmount(Math.min(left, max));
            left -= part.getAmount();
            Map<Integer, ItemStack> rest = p.getInventory().addItem(part);
            for (ItemStack r : rest.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), r);
            }
        }
    }

    // ---------- файл ----------

    public void load(YamlConfiguration yml) {
        data.clear();
        ConfigurationSection root = yml.getConfigurationSection("players");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            try {
                PlayerData d = new PlayerData();
                d.lastClaimDay = root.getLong(k + ".last-claim-day", -1);
                d.streak = root.getInt(k + ".streak", 0);
                data.put(UUID.fromString(k), d);
            } catch (Exception ignored) {
            }
        }
    }

    public void save(YamlConfiguration yml) {
        for (Map.Entry<UUID, PlayerData> e : data.entrySet()) {
            yml.set("players." + e.getKey() + ".last-claim-day", e.getValue().lastClaimDay);
            yml.set("players." + e.getKey() + ".streak", e.getValue().streak);
        }
    }
}
