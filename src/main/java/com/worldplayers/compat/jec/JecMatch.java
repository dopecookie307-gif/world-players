package com.worldplayers.compat.jec;

import net.neoforged.fml.ModList;

/**
 * JEC（Just Enough Characters / 通用拼音搜索）软兼容：**直接借它自带的拼音库**，不再自己硬编拼音表。
 *
 * <p>JEC 把 PinIn 的匹配逻辑放在 {@code me.towdium.jecharacters.utils.Match}：</p>
 * <ul>
 *   <li>{@code Match.contains(中文文本, 拼音串)}：全拼 / 首字母 / 简繁都支持；</li>
 *   <li>{@code Match.startsWith(中文文本, 拼音前缀)}：前缀匹配。</li>
 * </ul>
 *
 * <p><b>只在客户端、且装了 JEC 时才会加载这个类</b>（调用方先查 {@link #available()}，
 * 这个类里才 import JEC 的类型），没装 JEC 时不会有任何类加载错误。</p>
 */
public final class JecMatch {
    /** 是否装了 JEC（按 modId 查，不加载 JEC 的类）。 */
    public static boolean available() {
        try {
            return ModList.get().isLoaded("jecharacters");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 中文文本里是否包含这个查询串（支持拼音全拼 / 首字母 / 中文原文）。 */
    public static boolean contains(String text, String query) {
        if (text == null || query == null || query.isEmpty()) {
            return false;
        }
        try {
            return me.towdium.jecharacters.utils.Match.contains(text, query);
        } catch (Throwable ignored) {
            // JEC 版本不兼容 / 词典还没加载好：按「不匹配」处理，绝不崩溃
            return false;
        }
    }

    /** 中文文本是否以这个查询串开头（支持拼音前缀）。 */
    public static boolean startsWith(String text, String query) {
        if (text == null || query == null || query.isEmpty()) {
            return false;
        }
        if (!HAS_STARTS_WITH) {
            // 4.5.27 的 Match 没有 startsWith；没有就干脆不调，免得多项搜索时每次都抛 NoSuchMethodError
            return false;
        }
        try {
            return me.towdium.jecharacters.utils.Match.startsWith(text, query);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 运行期的 JEC 有没有 {@code Match.startsWith(String, String)}（4.5.27 没有，4.5.30 才有）。 */
    private static final boolean HAS_STARTS_WITH = detectStartsWith();

    private static boolean detectStartsWith() {
        try {
            me.towdium.jecharacters.utils.Match.class
                .getMethod("startsWith", String.class, String.class);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 中文文本的拼音键（给搜索按「匹配到多少」计分用）：{@code [全拼, 首字母]}，小写、去声调。
     *
     * <p>只取每个字的第一读音；遇到非汉字 / 查不到读音的字跳过。没有 JEC / 取不到返回 {@code null}。
     * 调用方要先查 {@link #available()}。</p>
     */
    @javax.annotation.Nullable
    public static String[] pinyinKeys(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            me.towdium.pinin.PinIn context = me.towdium.jecharacters.utils.Match.context;
            StringBuilder full = new StringBuilder();
            StringBuilder initials = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch < 0x4E00 || ch > 0x9FFF) {
                    continue;
                }
                me.towdium.pinin.elements.Char element = context.getChar(ch);
                if (element == null || element.pinyins() == null || element.pinyins().length == 0) {
                    continue;
                }
                String pinyin = element.pinyins()[0].toString().replaceAll("[0-9]", "")
                    .toLowerCase(java.util.Locale.ROOT);
                if (pinyin.isEmpty()) {
                    continue;
                }
                full.append(pinyin);
                initials.append(pinyin.charAt(0));
            }
            if (full.isEmpty()) {
                return null;
            }
            return new String[]{full.toString(), initials.toString()};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private JecMatch() {
    }
}
