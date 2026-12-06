package com.hs1n.heynightlib.util;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Convenience facade over {@link EnchantmentMergeAnalyzer} for inspecting anvil merge operations
 * and generating player-facing UI / tooltip warnings before enchantments are lost.
 */
public final class AnvilGuard {
    private AnvilGuard() {
    }

    public static EnchantmentMergeAnalyzer.MergeAnalysis inspect(ItemStack left, ItemStack right) {
        return EnchantmentMergeAnalyzer.analyze(left, right);
    }

    public static EnchantmentMergeAnalyzer.MergeAnalysis inspect(ItemStack left, ItemStack right, ItemStack result) {
        return EnchantmentMergeAnalyzer.analyze(left, right, result);
    }

    public static boolean hasEnchantmentLoss(ItemStack left, ItemStack right, ItemStack result) {
        return inspect(left, right, result).hasLoss();
    }

    public static List<Component> buildTooltipWarnings(ItemStack left, ItemStack right, ItemStack result) {
        return inspect(left, right, result).tooltipWarningLines();
    }

    public static Component buildBannerWarning(ItemStack left, ItemStack right, ItemStack result) {
        return inspect(left, right, result).bannerWarning();
    }
}
