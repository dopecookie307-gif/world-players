package com.worldplayers.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 物品允许页的搜索数据源（2026-12-15 晚）：全部物品 / 只含有饱食度的食物。
 *
 * <p>和 {@link BlockSearch} 同一套口径：中文 / 英文 / ID / 拼音（装了 JEC 才借）、
 * 匹配度百分比排序 + tag 命中同分优先。</p>
 */
public final class ItemSearch {
    public record Entry(Item item, String id, String path, String name, String enName,
                        String tag, int order, String pinyin, String initials) {
        public ItemStack stack() {
            return new ItemStack(this.item);
        }

        public String shortId() {
            return this.id.startsWith("minecraft:") ? this.id.substring("minecraft:".length()) : this.id;
        }
    }

    private static final boolean JEC = net.neoforged.fml.ModList.get().isLoaded("jecharacters");
    public static final int MATCH_LIMIT = 200;
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9_#@:./-]");
    private static final Map<String, Map<String, String>> LANG_CACHE = new HashMap<>();
    private static final Set<String> TAG_NAMES = new HashSet<>();
    private static List<Entry> allItems;
    private static List<Entry> foodItems;

    public static void invalidate() {
        allItems = null;
        foodItems = null;
        LANG_CACHE.clear();
        TAG_NAMES.clear();
    }

    /** 全部物品（foodOnly = 只含有饱食度的物品）。第一次调用时建表。 */
    public static List<Entry> entries(boolean foodOnly) {
        List<Entry> cached = foodOnly ? foodItems : allItems;
        if (cached != null) {
            return cached;
        }
        if (TAG_NAMES.isEmpty()) {
            for (TagKey<Item> tag : BuiltInRegistries.ITEM.getTagNames().toList()) {
                TAG_NAMES.add(tag.location().toString());
            }
        }
        List<Entry> list = new ArrayList<>();
        for (ResourceLocation location : BuiltInRegistries.ITEM.keySet()) {
            Item item = BuiltInRegistries.ITEM.get(location);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                continue;
            }
            ItemStack stack = new ItemStack(item);
            if (foodOnly) {
                FoodProperties food = stack.get(DataComponents.FOOD);
                if (food == null || food.nutrition() < 1) {
                    continue;
                }
            }
            String id = location.toString();
            String path = location.getPath();
            String name = stack.getHoverName().getString();
            String enName = englishName(item, location, path);
            String tag = firstTag(item);
            // 2026-12-16 步骤 2 收尾：同分排序必须用**真实注册 id**（keySet 是 HashMap 顺序，
            // 原来用循环计数当 order 会让「钻石」被一堆同分的装饰类物品挤到后面）
            int order = BuiltInRegistries.ITEM.getId(item);
            String pinyin = "";
            String initials = "";
            if (JEC) {
                String[] keys = com.worldplayers.compat.jec.JecMatch.pinyinKeys(name);
                if (keys != null) {
                    pinyin = keys[0];
                    initials = keys[1];
                }
            }
            list.add(new Entry(item, id, path, name, enName, tag, order, pinyin, initials));
        }
        List<Entry> result = List.copyOf(list);
        if (foodOnly) {
            foodItems = result;
        } else {
            allItems = result;
        }
        return result;
    }

    /**
     * 搜索：空输入 → 注册顺序前 64 个；{@code #tag} / {@code @modid} 精确前缀；
     * 其余按匹配度排序，同分按 tag 命中 + 注册顺序。
     */
    public static List<Entry> search(String raw, boolean foodOnly) {
        String input = raw == null ? "" : raw.strip();
        List<Entry> source = entries(foodOnly);
        if (input.isEmpty()) {
            return source.size() > 64 ? source.subList(0, 64) : source;
        }
        String normalized = input.toLowerCase(Locale.ROOT).replace(' ', '_');
        if (normalized.startsWith("#")) {
            return byTag(normalizeId(normalized.substring(1)), foodOnly);
        }
        if (normalized.startsWith("@")) {
            return byNamespace(normalizeId(normalized.substring(1)), source);
        }
        String idQuery = normalizeId(input);
        String nameQuery = normalized;
        List<Entry> tagFirst = new ArrayList<>();
        if (!idQuery.isEmpty() && TAG_NAMES.contains(withNamespace(idQuery))) {
            tagFirst.addAll(byTag(idQuery, foodOnly));
        }
        List<Scored> scored = new ArrayList<>();
        for (Entry entry : source) {
            int percent = percent(entry, nameQuery, idQuery);
            if (percent > 0) {
                scored.add(new Scored(entry, percent, tagRank(entry, idQuery)));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::percent).reversed()
            .thenComparingInt(Scored::tagRank)
            .thenComparingInt(s -> s.entry().order()));
        List<Entry> out = new ArrayList<>(tagFirst);
        for (Scored item : scored) {
            if (tagFirst.isEmpty() || !tagFirst.remove(item.entry())) {
                out.add(item.entry());
            }
            if (out.size() >= MATCH_LIMIT) {
                break;
            }
        }
        return out;
    }

    private record Scored(Entry entry, int percent, int tagRank) {
    }

    private static int percent(Entry entry, String nameQuery, String idQuery) {
        int best = 0;
        if (!nameQuery.isEmpty()) {
            best = Math.max(best, coverage(entry.name(), nameQuery));
            best = Math.max(best, coverage(normalizeName(entry.enName()), nameQuery));
            if (JEC && nameQuery.matches("[a-z0-9_]+")) {
                // 2026-12-16 步骤 2 收尾：先按「拼音匹配到多少」计分（钻石 zuanshi = 100），
                // JEC 的 contains 只做兜底（模糊匹配同分时靠注册 id 排先后）
                best = Math.max(best, pinyinScore(entry, nameQuery));
                if (com.worldplayers.compat.jec.JecMatch.startsWith(entry.name(), nameQuery)) {
                    best = Math.max(best, 80);
                } else if (com.worldplayers.compat.jec.JecMatch.contains(entry.name(), nameQuery)) {
                    best = Math.max(best, 70);
                }
            }
        }
        if (!idQuery.isEmpty()) {
            best = Math.max(best, coverage(entry.id(), idQuery));
            best = Math.max(best, coverage(entry.path(), idQuery));
        }
        return best;
    }

    private static int coverage(String text, String query) {
        if (text == null || text.isEmpty() || query == null || query.isEmpty()) {
            return 0;
        }
        if (text.equals(query)) {
            return 100;
        }
        if (text.contains(query)) {
            return Math.max(1, Math.round(query.length() * 100.0F / text.length()));
        }
        return 0;
    }

    /**
     * 拼音匹配分（0~100）：全拼 / 首字母的完整匹配优先，其次按「匹配到的字数占比」，
     * 最后才用 JEC 的那套模糊规则（zh→z、ang→an…）给个低分兜底。
     *
     * <p>查询里带下划线（例如输入法带出来的 {@code zuanshi_}）先去掉再比；
     * 拼音键在 {@link #entries(boolean)} 建表时只算一遍。</p>
     */
    private static int pinyinScore(Entry entry, String nameQuery) {
        String query = nameQuery.replace("_", "");
        if (query.isEmpty() || entry.pinyin().isEmpty()) {
            return 0;
        }
        int best = Math.max(coverage(entry.pinyin(), query),
            Math.min(95, coverage(entry.initials(), query)));
        if (best > 0) {
            return best;
        }
        String fuzzyQuery = fuzzyPinyin(query);
        if (fuzzyQuery.equals(query)) {
            return 0;
        }
        int fuzzy = Math.max(coverage(fuzzyPinyin(entry.pinyin()), fuzzyQuery),
            coverage(fuzzyPinyin(entry.initials()), fuzzyQuery));
        // 模糊命中的最高只给 70，保证真正的全拼 / 首字母匹配永远排在前面
        return Math.min(70, fuzzy * 7 / 10);
    }

    /** 跟 JEC 的默认模糊规则对齐：zh/ch/sh → z/c/s，ang/eng/ing → an/en/in。 */
    private static String fuzzyPinyin(String text) {
        return text.replace("zh", "z").replace("ch", "c").replace("sh", "s")
            .replace("ang", "an").replace("eng", "en").replace("ing", "in");
    }

    private static int tagRank(Entry entry, String idQuery) {
        return !idQuery.isEmpty() && tagMatches(entry.tag(), idQuery) ? 0 : 1;
    }

    private static List<Entry> byTag(String tagQuery, boolean foodOnly) {
        String tagName = withNamespace(normalizeId(tagQuery));
        ResourceLocation location = ResourceLocation.tryParse(tagName);
        if (location == null) {
            return List.of();
        }
        TagKey<Item> tag = TagKey.create(Registries.ITEM, location);
        List<Entry> out = new ArrayList<>();
        for (Entry entry : entries(foodOnly)) {
            if (entry.stack().is(tag)) {
                out.add(entry);
            }
        }
        return out.size() > MATCH_LIMIT ? out.subList(0, MATCH_LIMIT) : out;
    }

    private static List<Entry> byNamespace(String ns, List<Entry> source) {
        if (ns.isEmpty()) {
            return List.of();
        }
        List<Entry> out = new ArrayList<>();
        for (Entry entry : source) {
            if (entry.id().startsWith(ns + ":")) {
                out.add(entry);
            }
        }
        return out.size() > MATCH_LIMIT ? out.subList(0, MATCH_LIMIT) : out;
    }

    private static String normalizeId(String input) {
        if (input == null) {
            return "";
        }
        String text = input.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        text = NON_ALNUM.matcher(text).replaceAll("");
        if (text.startsWith("minecraft:")) {
            text = text.substring("minecraft:".length());
        }
        return text;
    }

    private static String normalizeName(String name) {
        if (name == null) {
            return "";
        }
        return name.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    private static String withNamespace(String id) {
        return id.contains(":") ? id : "minecraft:" + id;
    }

    private static boolean tagMatches(String tag, String query) {
        if (tag == null || tag.isEmpty()) {
            return false;
        }
        return tag.equals(query) || tag.equals(withNamespace(query));
    }

    private static String firstTag(Item item) {
        try {
            TreeSet<String> tags = new TreeSet<>();
            for (TagKey<Item> tag : item.builtInRegistryHolder().tags().toList()) {
                if ("minecraft".equals(tag.location().getNamespace())) {
                    tags.add(tag.location().toString());
                }
            }
            return tags.isEmpty() ? "" : tags.first();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static String englishName(Item item, ResourceLocation location, String path) {
        Map<String, String> lang = langCache(location.getNamespace());
        String value = lang.get(item.getDescriptionId());
        return value == null || value.isBlank() ? path : value;
    }

    private static Map<String, String> langCache(String namespace) {
        Map<String, String> cached = LANG_CACHE.get(namespace);
        if (cached != null) {
            return cached;
        }
        Map<String, String> values = new HashMap<>();
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                ResourceLocation file = ResourceLocation.fromNamespaceAndPath(namespace, "lang/en_us.json");
                var resource = minecraft.getResourceManager().getResource(file).orElse(null);
                if (resource != null) {
                    try (InputStream stream = resource.open();
                         InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                        JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                        for (String key : json.keySet()) {
                            if (json.get(key).isJsonPrimitive()) {
                                values.put(key, json.get(key).getAsString());
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 读不到就用 registry path 兜底
        }
        LANG_CACHE.put(namespace, values);
        return values;
    }

    private ItemSearch() {
    }
}
