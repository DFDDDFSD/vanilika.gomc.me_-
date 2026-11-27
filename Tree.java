package ru.settlement;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Дерево — центр поселения. Форма считается от основания, поэтому в файл пишем только координаты и тип. */
public final class Tree {

    public record Part(int x, int y, int z, boolean log) {
    }

    private Tree() {
    }

    public static List<Part> shape(int bx, int by, int bz, boolean cone) {
        return cone ? coneShape(bx, by, bz) : roundShape(bx, by, bz);
    }

    private static List<Part> roundShape(int bx, int by, int bz) {
        List<Part> parts = new ArrayList<>();
        for (int dy = 0; dy <= 5; dy++) parts.add(new Part(bx, by + dy, bz, true));

        for (int dy = 3; dy <= 4; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                    if (dx == 0 && dz == 0) continue;
                    parts.add(new Part(bx + dx, by + dy, bz + dz, false));
                }
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                parts.add(new Part(bx + dx, by + 5, bz + dz, false));
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) == 1 && Math.abs(dz) == 1) continue;
                parts.add(new Part(bx + dx, by + 6, bz + dz, false));
            }
        }
        return parts;
    }

    /** Ель: высокий ствол и конус из листвы */
    private static List<Part> coneShape(int bx, int by, int bz) {
        List<Part> parts = new ArrayList<>();
        for (int dy = 0; dy <= 6; dy++) parts.add(new Part(bx, by + dy, bz, true));
        int[] radii = {-1, -1, 3, 2, 2, 1, 1, 0};
        for (int dy = 2; dy <= 7; dy++) {
            int r = radii[dy];
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > r) continue;
                    if (dx == 0 && dz == 0 && dy <= 6) continue;
                    parts.add(new Part(bx + dx, by + dy, bz + dz, false));
                }
            }
        }
        return parts;
    }

    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((y + 2048) & 0xFFFL);
    }

    public static Set<Long> keys(int bx, int by, int bz, TreeType type) {
        Set<Long> set = new HashSet<>();
        for (Part p : shape(bx, by, bz, type.cone)) set.add(pack(p.x(), p.y(), p.z()));
        return set;
    }

    public static void place(World w, int bx, int by, int bz, TreeType type) {
        for (Part p : shape(bx, by, bz, type.cone)) {
            Block b = w.getBlockAt(p.x(), p.y(), p.z());
            if (!(b.isEmpty() || b.isReplaceable() || Tag.LEAVES.isTagged(b.getType()))) continue;
            if (p.log()) {
                b.setType(type.log, false);
            } else {
                BlockData data = type.leaves.createBlockData();
                if (data instanceof Leaves lv) lv.setPersistent(true);
                b.setBlockData(data, false);
            }
        }
    }

    public static void remove(World w, int bx, int by, int bz, TreeType type) {
        for (Part p : shape(bx, by, bz, type.cone)) {
            Block b = w.getBlockAt(p.x(), p.y(), p.z());
            Material m = b.getType();
            if (m == type.log || m == type.leaves) {
                b.setType(Material.AIR, false);
            }
        }
    }

    /**
     * Ищет высоту, где можно стоять: снизу твёрдый блок, на этой высоте и над ней — не твёрдые.
     * Возвращает Integer.MIN_VALUE, если не нашла.
     */
    public static int groundY(World w, int x, int z, int nearY, int up, int down) {
        for (int y = nearY + up; y >= nearY - down; y--) {
            Block below = w.getBlockAt(x, y - 1, z);
            Block here = w.getBlockAt(x, y, z);
            Block above = w.getBlockAt(x, y + 1, z);
            if (below.getType().isSolid() && !here.getType().isSolid() && !here.isLiquid()
                    && !above.getType().isSolid()) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }
}
