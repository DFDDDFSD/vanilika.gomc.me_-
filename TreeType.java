package ru.settlement;

import org.bukkit.Material;

/** Все деревья Minecraft, которые можно выбрать как центр поселения */
public enum TreeType {
    OAK("Дуб", Material.OAK_LOG, Material.OAK_LEAVES, Material.OAK_SAPLING, false),
    SPRUCE("Ель", Material.SPRUCE_LOG, Material.SPRUCE_LEAVES, Material.SPRUCE_SAPLING, true),
    BIRCH("Берёза", Material.BIRCH_LOG, Material.BIRCH_LEAVES, Material.BIRCH_SAPLING, false),
    JUNGLE("Тропическое", Material.JUNGLE_LOG, Material.JUNGLE_LEAVES, Material.JUNGLE_SAPLING, false),
    ACACIA("Акация", Material.ACACIA_LOG, Material.ACACIA_LEAVES, Material.ACACIA_SAPLING, false),
    DARK_OAK("Тёмный дуб", Material.DARK_OAK_LOG, Material.DARK_OAK_LEAVES, Material.DARK_OAK_SAPLING, false),
    MANGROVE("Мангровое", Material.MANGROVE_LOG, Material.MANGROVE_LEAVES, Material.MANGROVE_PROPAGULE, false),
    CHERRY("Вишня", Material.CHERRY_LOG, Material.CHERRY_LEAVES, Material.CHERRY_SAPLING, false),
    PALE_OAK("Бледный дуб", Material.PALE_OAK_LOG, Material.PALE_OAK_LEAVES, Material.PALE_OAK_SAPLING, false),
    CRIMSON("Багровое", Material.CRIMSON_STEM, Material.NETHER_WART_BLOCK, Material.CRIMSON_FUNGUS, false),
    WARPED("Искажённое", Material.WARPED_STEM, Material.WARPED_WART_BLOCK, Material.WARPED_FUNGUS, false);

    public final String title;
    public final Material log;
    public final Material leaves;
    public final Material icon;
    /** true = коническая форма (как ель) */
    public final boolean cone;

    TreeType(String title, Material log, Material leaves, Material icon, boolean cone) {
        this.title = title;
        this.log = log;
        this.leaves = leaves;
        this.icon = icon;
        this.cone = cone;
    }

    public static TreeType from(String name) {
        if (name == null) return CHERRY;
        try {
            return valueOf(name.toUpperCase());
        } catch (IllegalArgumentException e) {
            return CHERRY;
        }
    }
}
