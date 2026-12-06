package com.hs1n.heynightlib.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight server-side text formatter converting MiniMessage-like tags
 * ({@code <red>}, {@code <#RRGGBB>}, {@code <bold>}, {@code <italic>}, {@code <underlined>},
 * {@code <strikethrough>}, {@code <obfuscated>}, {@code <gradient:#HEX1:#HEX2>text</gradient>},
 * {@code <reset>}) and legacy {@code &}-codes ({@code &a}, {@code &l}, {@code &#RRGGBB}, {@code &r})
 * into vanilla {@link MutableComponent} trees using {@link Style} and {@link TextColor}.
 */
public final class TextFormatter {
    private static final Map<String, Integer> NAMED_COLORS = new HashMap<>();

    static {
        NAMED_COLORS.put("black", 0x000000);
        NAMED_COLORS.put("dark_blue", 0x0000AA);
        NAMED_COLORS.put("dark_green", 0x00AA00);
        NAMED_COLORS.put("dark_aqua", 0x00AAAA);
        NAMED_COLORS.put("dark_red", 0xAA0000);
        NAMED_COLORS.put("dark_purple", 0xAA00AA);
        NAMED_COLORS.put("gold", 0xFFAA00);
        NAMED_COLORS.put("gray", 0xAAAAAA);
        NAMED_COLORS.put("grey", 0xAAAAAA);
        NAMED_COLORS.put("dark_gray", 0x555555);
        NAMED_COLORS.put("dark_grey", 0x555555);
        NAMED_COLORS.put("blue", 0x5555FF);
        NAMED_COLORS.put("green", 0x55FF55);
        NAMED_COLORS.put("aqua", 0x55FFFF);
        NAMED_COLORS.put("red", 0xFF5555);
        NAMED_COLORS.put("light_purple", 0xFF55FF);
        NAMED_COLORS.put("yellow", 0xFFFF55);
        NAMED_COLORS.put("white", 0xFFFFFF);
    }

    private TextFormatter() {
    }

    public static MutableComponent parse(String input) {
        return parse(input, Style.EMPTY);
    }

    public static MutableComponent parseNoItalic(String input) {
        return parse(input, Style.EMPTY.withItalic(false));
    }

    public static MutableComponent parse(String input, Style baseStyle) {
        Style rootStyle = baseStyle == null ? Style.EMPTY : baseStyle;
        if (input == null || input.isEmpty()) {
            return Component.empty().withStyle(rootStyle);
        }

        MutableComponent root = Component.empty().withStyle(rootStyle);
        Style current = rootStyle;
        Deque<TextColor> colorStack = new ArrayDeque<>();
        StringBuilder buffer = new StringBuilder();

        int len = input.length();
        int i = 0;
        while (i < len) {
            char ch = input.charAt(i);

            // 1. MiniMessage-like tag: <...>
            if (ch == '<') {
                int closeIdx = input.indexOf('>', i + 1);
                if (closeIdx > i + 1) {
                    String rawTag = input.substring(i + 1, closeIdx).trim();
                    String lowerTag = rawTag.toLowerCase(Locale.ROOT);

                    // Gradient block: <gradient:#HEX1:#HEX2[:#HEX3...]>...</gradient>
                    if (lowerTag.startsWith("gradient:")) {
                        int[] stops = parseGradientStops(rawTag.substring("gradient:".length()));
                        if (stops != null && stops.length >= 2) {
                            flushBuffer(root, buffer, current);
                            int endTagIdx = findClosingGradient(input, closeIdx + 1);
                            String inner;
                            int nextPos;
                            if (endTagIdx >= 0) {
                                inner = input.substring(closeIdx + 1, endTagIdx);
                                nextPos = endTagIdx + "</gradient>".length();
                            } else {
                                inner = input.substring(closeIdx + 1);
                                nextPos = len;
                            }
                            appendGradient(root, inner, stops, current);
                            i = nextPos;
                            continue;
                        }
                    }

                    TagResult tagResult = applyTag(lowerTag, current, rootStyle, colorStack);
                    if (tagResult != null) {
                        flushBuffer(root, buffer, current);
                        current = tagResult.nextStyle;
                        i = closeIdx + 1;
                        continue;
                    }
                }
            }

            // 2. Legacy '&' formatting codes (including &#RRGGBB)
            if (ch == '&' && i + 1 < len) {
                char code = input.charAt(i + 1);
                if (code == '#' && i + 7 < len) {
                    Integer rgb = parseHexRgb(input.substring(i + 2, i + 8));
                    if (rgb != null) {
                        flushBuffer(root, buffer, current);
                        current = rootStyle.withColor(TextColor.fromRgb(rgb));
                        i += 8;
                        continue;
                    }
                }
                Style legacyNext = applyLegacyCode(code, current, rootStyle);
                if (legacyNext != null) {
                    flushBuffer(root, buffer, current);
                    current = legacyNext;
                    i += 2;
                    continue;
                }
            }

            buffer.append(ch);
            i++;
        }

        flushBuffer(root, buffer, current);
        return root;
    }

    public static String stripFormatting(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        return parse(input).getString();
    }

    private static void flushBuffer(MutableComponent root, StringBuilder buffer, Style style) {
        if (buffer.length() == 0) {
            return;
        }
        root.append(Component.literal(buffer.toString()).withStyle(style));
        buffer.setLength(0);
    }

    private record TagResult(Style nextStyle) {
    }

    private static TagResult applyTag(
            String tag,
            Style current,
            Style rootStyle,
            Deque<TextColor> colorStack
    ) {
        if (tag.isEmpty()) {
            return null;
        }

        // Reset
        if (tag.equals("reset") || tag.equals("r")) {
            colorStack.clear();
            return new TagResult(rootStyle);
        }

        // Closing color / gradient tag
        if (tag.startsWith("/")) {
            String closing = tag.substring(1);
            switch (closing) {
                case "bold", "b" -> {
                    return new TagResult(current.withBold(false));
                }
                case "italic", "i", "em" -> {
                    return new TagResult(current.withItalic(false));
                }
                case "underlined", "u" -> {
                    return new TagResult(current.withUnderlined(false));
                }
                case "strikethrough", "st" -> {
                    return new TagResult(current.withStrikethrough(false));
                }
                case "obfuscated", "obf" -> {
                    return new TagResult(current.withObfuscated(false));
                }
                case "gradient" -> {
                    return new TagResult(current);
                }
                case "color", "c" -> {
                    TextColor prev = colorStack.pollFirst();
                    return new TagResult(current.withColor(prev != null ? prev : rootStyle.getColor()));
                }
                default -> {
                    if (resolveColorRgb(closing) != null) {
                        TextColor prev = colorStack.pollFirst();
                        return new TagResult(current.withColor(prev != null ? prev : rootStyle.getColor()));
                    }
                    return null;
                }
            }
        }

        // Negated decoration: <!italic>, <!bold>, etc.
        if (tag.startsWith("!")) {
            String negated = tag.substring(1);
            return switch (negated) {
                case "bold", "b" -> new TagResult(current.withBold(false));
                case "italic", "i", "em" -> new TagResult(current.withItalic(false));
                case "underlined", "u" -> new TagResult(current.withUnderlined(false));
                case "strikethrough", "st" -> new TagResult(current.withStrikethrough(false));
                case "obfuscated", "obf" -> new TagResult(current.withObfuscated(false));
                default -> null;
            };
        }

        // Decorations
        switch (tag) {
            case "bold", "b" -> {
                return new TagResult(current.withBold(true));
            }
            case "italic", "i", "em" -> {
                return new TagResult(current.withItalic(true));
            }
            case "underlined", "u" -> {
                return new TagResult(current.withUnderlined(true));
            }
            case "strikethrough", "st" -> {
                return new TagResult(current.withStrikethrough(true));
            }
            case "obfuscated", "obf" -> {
                return new TagResult(current.withObfuscated(true));
            }
            default -> {
            }
        }

        // Color tags: <red>, <#RRGGBB>, <color:#RRGGBB>, <c:#RRGGBB>
        String colorToken = tag;
        if (tag.startsWith("color:")) {
            colorToken = tag.substring("color:".length());
        } else if (tag.startsWith("c:")) {
            colorToken = tag.substring("c:".length());
        }
        Integer rgb = resolveColorRgb(colorToken);
        if (rgb != null) {
            if (current.getColor() != null && colorStack.size() < 64) {
                colorStack.push(current.getColor());
            }
            return new TagResult(current.withColor(TextColor.fromRgb(rgb)));
        }

        return null;
    }

    private static Style applyLegacyCode(char rawCode, Style current, Style rootStyle) {
        char code = Character.toLowerCase(rawCode);
        return switch (code) {
            case '0' -> rootStyle.withColor(ChatFormatting.BLACK);
            case '1' -> rootStyle.withColor(ChatFormatting.DARK_BLUE);
            case '2' -> rootStyle.withColor(ChatFormatting.DARK_GREEN);
            case '3' -> rootStyle.withColor(ChatFormatting.DARK_AQUA);
            case '4' -> rootStyle.withColor(ChatFormatting.DARK_RED);
            case '5' -> rootStyle.withColor(ChatFormatting.DARK_PURPLE);
            case '6' -> rootStyle.withColor(ChatFormatting.GOLD);
            case '7' -> rootStyle.withColor(ChatFormatting.GRAY);
            case '8' -> rootStyle.withColor(ChatFormatting.DARK_GRAY);
            case '9' -> rootStyle.withColor(ChatFormatting.BLUE);
            case 'a' -> rootStyle.withColor(ChatFormatting.GREEN);
            case 'b' -> rootStyle.withColor(ChatFormatting.AQUA);
            case 'c' -> rootStyle.withColor(ChatFormatting.RED);
            case 'd' -> rootStyle.withColor(ChatFormatting.LIGHT_PURPLE);
            case 'e' -> rootStyle.withColor(ChatFormatting.YELLOW);
            case 'f' -> rootStyle.withColor(ChatFormatting.WHITE);
            case 'k' -> current.withObfuscated(true);
            case 'l' -> current.withBold(true);
            case 'm' -> current.withStrikethrough(true);
            case 'n' -> current.withUnderlined(true);
            case 'o' -> current.withItalic(true);
            case 'r' -> rootStyle;
            default -> null;
        };
    }

    private static int findClosingGradient(String input, int fromIndex) {
        String lower = input.toLowerCase(Locale.ROOT);
        return lower.indexOf("</gradient>", fromIndex);
    }

    private static int[] parseGradientStops(String spec) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        String[] parts = spec.split(":");
        List<Integer> colors = new ArrayList<>(parts.length);
        for (String part : parts) {
            Integer rgb = resolveColorRgb(part.trim().toLowerCase(Locale.ROOT));
            if (rgb == null) {
                return null;
            }
            colors.add(rgb);
        }
        if (colors.size() < 2) {
            return null;
        }
        int[] out = new int[colors.size()];
        for (int i = 0; i < colors.size(); i++) {
            out[i] = colors.get(i);
        }
        return out;
    }

    private static void appendGradient(MutableComponent root, String inner, int[] stops, Style outerStyle) {
        // First parse inner formatting (decorations like <bold>/<italic>/&l) without losing text.
        List<StyledChar> chars = collectStyledChars(inner, outerStyle);
        int total = chars.size();
        if (total == 0) {
            return;
        }
        if (total == 1) {
            StyledChar sc = chars.get(0);
            root.append(Component.literal(sc.text).withStyle(sc.style.withColor(TextColor.fromRgb(stops[0]))));
            return;
        }

        int segments = stops.length - 1;
        for (int idx = 0; idx < total; idx++) {
            double progress = (double) idx / (double) (total - 1);
            double scaled = progress * segments;
            int segIdx = Math.min(segments - 1, (int) Math.floor(scaled));
            double localT = scaled - segIdx;
            int rgb = interpolateRgb(stops[segIdx], stops[segIdx + 1], localT);
            StyledChar sc = chars.get(idx);
            root.append(Component.literal(sc.text).withStyle(sc.style.withColor(TextColor.fromRgb(rgb))));
        }
    }

    private record StyledChar(String text, Style style) {
    }

    private static List<StyledChar> collectStyledChars(String input, Style baseStyle) {
        List<StyledChar> out = new ArrayList<>();
        Style current = baseStyle;
        Deque<TextColor> dummyStack = new ArrayDeque<>();
        int len = input.length();
        int i = 0;
        while (i < len) {
            char ch = input.charAt(i);
            if (ch == '<') {
                int closeIdx = input.indexOf('>', i + 1);
                if (closeIdx > i + 1) {
                    String lowerTag = input.substring(i + 1, closeIdx).trim().toLowerCase(Locale.ROOT);
                    TagResult res = applyTag(lowerTag, current, baseStyle, dummyStack);
                    if (res != null) {
                        current = res.nextStyle;
                        i = closeIdx + 1;
                        continue;
                    }
                }
            }
            if (ch == '&' && i + 1 < len) {
                Style legacy = applyLegacyCode(input.charAt(i + 1), current, baseStyle);
                if (legacy != null) {
                    current = legacy;
                    i += 2;
                    continue;
                }
            }
            int cp = input.codePointAt(i);
            int charCount = Character.charCount(cp);
            out.add(new StyledChar(input.substring(i, i + charCount), current));
            i += charCount;
        }
        return out;
    }

    private static int interpolateRgb(int c1, int c2, double t) {
        int r1 = (c1 >> 16) & 0xFF;
        int g1 = (c1 >> 8) & 0xFF;
        int b1 = c1 & 0xFF;
        int r2 = (c2 >> 16) & 0xFF;
        int g2 = (c2 >> 8) & 0xFF;
        int b2 = c2 & 0xFF;

        int r = (int) Math.round(r1 + (r2 - r1) * t);
        int g = (int) Math.round(g1 + (g2 - g1) * t);
        int b = (int) Math.round(b1 + (b2 - b1) * t);
        return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    private static Integer resolveColorRgb(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        if (token.startsWith("#")) {
            return parseHexRgb(token.substring(1));
        }
        return NAMED_COLORS.get(token);
    }

    private static Integer parseHexRgb(String hex) {
        if (hex == null || hex.length() != 6) {
            return null;
        }
        for (int i = 0; i < 6; i++) {
            char c = hex.charAt(i);
            boolean valid = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!valid) {
                return null;
            }
        }
        try {
            return Integer.parseInt(hex, 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
