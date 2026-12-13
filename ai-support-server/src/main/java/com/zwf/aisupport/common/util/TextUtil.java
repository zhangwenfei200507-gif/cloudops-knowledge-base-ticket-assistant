package com.zwf.aisupport.common.util;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextUtil {
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{IsHan}]{2,}|[a-z0-9][a-z0-9+#./_-]{1,}");

    private TextUtil() {
    }

    public static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    public static String normalizeSearchText(String value) {
        return safeLower(value).replaceAll("\\s+", " ").trim();
    }

    public static boolean containsAny(String text, String... terms) {
        String normalized = text == null ? "" : text;
        for (String term : terms) {
            if (normalized.contains(term)) {
                return true;
            }
        }
        return false;
    }

    public static String limit(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength).trim();
    }

    /**
     * 生成兼容中英文的稳定去重签名，避免非 ASCII 字符被清空后导致不同中文知识点碰撞丢失。
     */
    public static String unicodeSignature(String value, int maxLength) {
        String normalized = normalizeSearchText(value).replaceAll("[^\\p{L}\\p{N}]+", "");
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 提取中英文技术词元集合（英文保留长度 >= 3 或含数字/符号的技术词，中文提取 2-gram 及连续片段）。
     */
    public static Set<String> extractBilingualTerms(String text, int maxTerms) {
        Set<String> terms = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return terms;
        }
        String normalized = normalizeSearchText(text);
        Matcher matcher = TOKEN_PATTERN.matcher(normalized);
        while (matcher.find() && terms.size() < maxTerms) {
            String token = matcher.group();
            if (isChineseSegment(token)) {
                if (token.length() <= 6) {
                    terms.add(token);
                }
                for (int i = 0; i < token.length() - 1 && terms.size() < maxTerms; i++) {
                    terms.add(token.substring(i, i + 2));
                }
            } else if (token.length() >= 3 || token.matches(".*\\d.*")) {
                terms.add(token);
            }
        }
        return terms;
    }

    private static boolean isChineseSegment(String token) {
        return !token.isEmpty() && Character.UnicodeScript.of(token.charAt(0)) == Character.UnicodeScript.HAN;
    }
}
