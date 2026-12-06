package com.hs1n.heynightlib.util;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cross-version anvil enchantment merge analyzer ({@code mc_26}, {@code mc_1_21_11}, {@code mc_1_21_1}).
 * Detects mutually exclusive enchantments, incompatible enchantments transferred from books/items,
 * overwritten enchantments, and level downgrades before an anvil merge executes.
 */
public final class EnchantmentMergeAnalyzer {
    private static final List<Set<String>> EXCLUSIVE_GROUPS = List.of(
            Set.of("sharpness", "smite", "bane_of_arthropods", "density", "breach"),
            Set.of("protection", "blast_protection", "fire_protection", "projectile_protection"),
            Set.of("fortune", "silk_touch"),
            Set.of("infinity", "mending"),
            Set.of("depth_strider", "frost_walker"),
            Set.of("multishot", "piercing"),
            Set.of("riptide", "loyalty"),
            Set.of("riptide", "channeling")
    );

    public enum SourceSide {
        LEFT,
        RIGHT
    }

    public enum LossReason {
        MUTUAL_CONFLICT,
        INCOMPATIBLE_ITEM,
        OVERWRITTEN,
        DOWNGRADED
    }

    public record LostEnchantment(
            Holder<Enchantment> enchantment,
            int level,
            int resultingLevel,
            SourceSide sourceSide,
            LossReason reason,
            Holder<Enchantment> conflictingWith
    ) {
        public Component displayName() {
            return Enchantment.getFullname(enchantment, Math.max(1, level));
        }

        public Component conflictingDisplayName() {
            return conflictingWith == null ? Component.empty() : Enchantment.getFullname(conflictingWith, 1);
        }

        public Component toTooltipLine() {
            return switch (reason) {
                case MUTUAL_CONFLICT -> {
                    if (conflictingWith != null) {
                        yield Component.translatable(
                                "heynightlib.anvil.warning.lost_conflict",
                                displayName().copy().withStyle(ChatFormatting.RED),
                                conflictingDisplayName().copy().withStyle(ChatFormatting.GOLD)
                        ).withStyle(ChatFormatting.YELLOW);
                    }
                    yield Component.translatable(
                            "heynightlib.anvil.warning.lost_generic",
                            displayName().copy().withStyle(ChatFormatting.RED)
                    ).withStyle(ChatFormatting.YELLOW);
                }
                case INCOMPATIBLE_ITEM -> Component.translatable(
                        "heynightlib.anvil.warning.lost_incompatible",
                        displayName().copy().withStyle(ChatFormatting.RED)
                ).withStyle(ChatFormatting.YELLOW);
                case DOWNGRADED -> Component.translatable(
                        "heynightlib.anvil.warning.downgraded",
                        displayName().copy().withStyle(ChatFormatting.RED),
                        resultingLevel
                ).withStyle(ChatFormatting.YELLOW);
                case OVERWRITTEN -> Component.translatable(
                        "heynightlib.anvil.warning.lost_generic",
                        displayName().copy().withStyle(ChatFormatting.RED)
                ).withStyle(ChatFormatting.YELLOW);
            };
        }
    }

    public record MergeAnalysis(List<LostEnchantment> lostEnchantments) {
        public static final MergeAnalysis EMPTY = new MergeAnalysis(List.of());

        public boolean hasLoss() {
            return lostEnchantments != null && !lostEnchantments.isEmpty();
        }

        public List<LostEnchantment> lostFromLeft() {
            if (!hasLoss()) return List.of();
            List<LostEnchantment> out = new ArrayList<>();
            for (LostEnchantment e : lostEnchantments) {
                if (e.sourceSide() == SourceSide.LEFT) out.add(e);
            }
            return Collections.unmodifiableList(out);
        }

        public List<LostEnchantment> lostFromRight() {
            if (!hasLoss()) return List.of();
            List<LostEnchantment> out = new ArrayList<>();
            for (LostEnchantment e : lostEnchantments) {
                if (e.sourceSide() == SourceSide.RIGHT) out.add(e);
            }
            return Collections.unmodifiableList(out);
        }

        public String lostNamesCsv() {
            if (!hasLoss()) return "";
            StringBuilder sb = new StringBuilder();
            for (LostEnchantment e : lostEnchantments) {
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(e.displayName().getString());
            }
            return sb.toString();
        }

        public List<Component> tooltipWarningLines() {
            if (!hasLoss()) return List.of();
            List<Component> lines = new ArrayList<>(lostEnchantments.size() + 1);
            lines.add(Component.translatable("heynightlib.anvil.warning.header")
                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            for (LostEnchantment lost : lostEnchantments) {
                lines.add(Component.literal(" • ").withStyle(ChatFormatting.DARK_RED)
                        .append(lost.toTooltipLine()));
            }
            return Collections.unmodifiableList(lines);
        }

        public Component bannerWarning() {
            if (!hasLoss()) return Component.empty();
            MutableComponent list = Component.empty();
            for (int i = 0; i < lostEnchantments.size(); i++) {
                if (i > 0) {
                    list.append(Component.literal(", ").withStyle(ChatFormatting.GOLD));
                }
                list.append(lostEnchantments.get(i).displayName().copy().withStyle(ChatFormatting.RED));
            }
            return Component.translatable("heynightlib.anvil.warning.banner", list)
                    .withStyle(ChatFormatting.GOLD);
        }
    }

    private EnchantmentMergeAnalyzer() {
    }

    /**
     * Predicts enchantments that will be lost when merging {@code left} with {@code right} in an anvil.
     */
    public static MergeAnalysis analyze(ItemStack left, ItemStack right) {
        if (left == null || left.isEmpty() || right == null || right.isEmpty()) {
            return MergeAnalysis.EMPTY;
        }
        ItemEnchantments rightEnchants = EnchantmentHelper.getEnchantmentsForCrafting(right);
        if (rightEnchants.isEmpty()) {
            return MergeAnalysis.EMPTY;
        }
        ItemEnchantments leftEnchants = EnchantmentHelper.getEnchantmentsForCrafting(left);
        boolean leftIsBook = left.is(Items.ENCHANTED_BOOK);
        boolean rightIsBook = right.is(Items.ENCHANTED_BOOK);
        if (!rightIsBook && left.getItem() != right.getItem()) {
            return MergeAnalysis.EMPTY;
        }

        List<LostEnchantment> lost = new ArrayList<>();
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : rightEnchants.entrySet()) {
            Holder<Enchantment> rightHolder = entry.getKey();
            int rightLevel = entry.getIntValue();
            if (rightLevel <= 0) continue;

            if (leftEnchants.getLevel(rightHolder) > 0) {
                continue;
            }

            Holder<Enchantment> conflict = findConflict(leftEnchants, rightHolder);
            if (conflict != null) {
                lost.add(new LostEnchantment(rightHolder, rightLevel, 0, SourceSide.RIGHT, LossReason.MUTUAL_CONFLICT, conflict));
            } else if (!leftIsBook && !canEnchantSafely(rightHolder, left)) {
                lost.add(new LostEnchantment(rightHolder, rightLevel, 0, SourceSide.RIGHT, LossReason.INCOMPATIBLE_ITEM, null));
            }
        }
        return lost.isEmpty() ? MergeAnalysis.EMPTY : new MergeAnalysis(Collections.unmodifiableList(lost));
    }

    /**
     * Compares both input items ({@code left}, {@code right}) against the actual anvil {@code result}
     * stack, catching lost, overwritten, or downgraded enchantments from either side.
     */
    public static MergeAnalysis analyze(ItemStack left, ItemStack right, ItemStack result) {
        if (left == null || left.isEmpty() || right == null || right.isEmpty()) {
            return MergeAnalysis.EMPTY;
        }
        if (result == null || result.isEmpty()) {
            return analyze(left, right);
        }

        ItemEnchantments leftEnchants = EnchantmentHelper.getEnchantmentsForCrafting(left);
        ItemEnchantments rightEnchants = EnchantmentHelper.getEnchantmentsForCrafting(right);
        ItemEnchantments resultEnchants = EnchantmentHelper.getEnchantmentsForCrafting(result);
        boolean leftIsBook = left.is(Items.ENCHANTED_BOOK);

        List<LostEnchantment> lost = new ArrayList<>();

        for (Object2IntMap.Entry<Holder<Enchantment>> entry : leftEnchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int leftLevel = entry.getIntValue();
            if (leftLevel <= 0) continue;
            int resLevel = resultEnchants.getLevel(holder);
            if (resLevel <= 0) {
                Holder<Enchantment> conflict = findConflict(rightEnchants, holder);
                LossReason reason = conflict != null ? LossReason.MUTUAL_CONFLICT : LossReason.OVERWRITTEN;
                lost.add(new LostEnchantment(holder, leftLevel, 0, SourceSide.LEFT, reason, conflict));
            } else if (resLevel < leftLevel) {
                lost.add(new LostEnchantment(holder, leftLevel, resLevel, SourceSide.LEFT, LossReason.DOWNGRADED, null));
            }
        }

        for (Object2IntMap.Entry<Holder<Enchantment>> entry : rightEnchants.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int rightLevel = entry.getIntValue();
            if (rightLevel <= 0) continue;
            int resLevel = resultEnchants.getLevel(holder);
            if (resLevel <= 0) {
                Holder<Enchantment> conflict = findConflict(leftEnchants, holder);
                LossReason reason;
                if (conflict != null) {
                    reason = LossReason.MUTUAL_CONFLICT;
                } else if (!leftIsBook && !canEnchantSafely(holder, left)) {
                    reason = LossReason.INCOMPATIBLE_ITEM;
                } else {
                    reason = LossReason.OVERWRITTEN;
                }
                lost.add(new LostEnchantment(holder, rightLevel, 0, SourceSide.RIGHT, reason, conflict));
            } else if (resLevel < rightLevel && leftEnchants.getLevel(holder) < rightLevel) {
                lost.add(new LostEnchantment(holder, rightLevel, resLevel, SourceSide.RIGHT, LossReason.DOWNGRADED, null));
            }
        }

        return lost.isEmpty() ? MergeAnalysis.EMPTY : new MergeAnalysis(Collections.unmodifiableList(lost));
    }

    /**
     * Checks whether two enchantments can coexist on the same item, combining vanilla's
     * {@link Enchantment#areCompatible} with explicit exclusive-group protection.
     */
    public static boolean areCompatibleForAnvil(Holder<Enchantment> a, Holder<Enchantment> b) {
        if (a == null || b == null) return true;
        if (a.equals(b)) return true;
        try {
            if (!Enchantment.areCompatible(a, b)) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        return !areKnownExclusivePaths(extractPath(a), extractPath(b));
    }

    public static boolean areKnownExclusivePaths(String pathA, String pathB) {
        if (pathA == null || pathB == null || pathA.equals(pathB)) {
            return false;
        }
        String a = pathA.toLowerCase(Locale.ROOT);
        String b = pathB.toLowerCase(Locale.ROOT);
        for (Set<String> group : EXCLUSIVE_GROUPS) {
            if (group.contains(a) && group.contains(b)) {
                return true;
            }
        }
        return false;
    }

    private static Holder<Enchantment> findConflict(ItemEnchantments against, Holder<Enchantment> candidate) {
        if (against == null || against.isEmpty() || candidate == null) {
            return null;
        }
        for (Holder<Enchantment> existing : against.keySet()) {
            if (!existing.equals(candidate) && !areCompatibleForAnvil(existing, candidate)) {
                return existing;
            }
        }
        return null;
    }

    private static boolean canEnchantSafely(Holder<Enchantment> holder, ItemStack target) {
        try {
            return holder != null && holder.isBound() && holder.value().canEnchant(target);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String extractPath(Holder<Enchantment> holder) {
        if (holder == null) return null;
        return holder.unwrapKey()
                .map(ResourceKey::toString)
                .map(full -> {
                    // ResourceKey[minecraft:enchantment / minecraft:sharpness] -> sharpness
                    int colon = full.lastIndexOf(':');
                    if (colon >= 0) {
                        String tail = full.substring(colon + 1);
                        int bracket = tail.indexOf(']');
                        return bracket >= 0 ? tail.substring(0, bracket).trim() : tail.trim();
                    }
                    return null;
                })
                .orElse(null);
    }
}
