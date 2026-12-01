package com.ysmstudio;

/** Warna cadangan untuk blok vanilla / tekstur yang tidak ada di JAR. */
public final class McColors {
    static final String[][] T = {
        {"grass", "5FA040"}, {"dirt", "8B5E3C"}, {"podzol", "6B4A2B"}, {"mud", "4A3B34"}, {"sand", "E0D3A0"}, {"gravel", "8A8583"}, {"stone", "808080"},
        {"deepslate", "4A4A50"}, {"cobble", "787878"}, {"andesite", "888A88"}, {"diorite", "B8B8B8"}, {"granite", "9A6B58"}, {"brick", "9B4F3F"},
        {"oak_log", "6B5230"}, {"log", "5A4528"}, {"wood", "5A4528"}, {"planks", "B8945A"}, {"spruce", "7A5A36"}, {"birch", "D5C98C"},
        {"leaves", "4E8F2E"}, {"snow", "F5FAFA"}, {"ice", "9CC8F0"}, {"glass", "BFE3F2"}, {"water", "3F76E4"}, {"lava", "E8590C"},
        {"white", "F0F0F0"}, {"light_gray", "9A9A9A"}, {"gray", "4A4A4A"}, {"black", "1D1D21"}, {"brown", "835432"}, {"red", "B02E26"},
        {"orange", "F9801D"}, {"yellow", "FED83D"}, {"lime", "80C71F"}, {"green", "5E7C16"}, {"cyan", "169C9C"}, {"light_blue", "3AB3DA"},
        {"blue", "3C44AA"}, {"purple", "8932B8"}, {"magenta", "C74EBD"}, {"pink", "F38BAA"}, {"quartz", "EDE6DD"}, {"terracotta", "985E43"},
        {"iron", "D8D8D8"}, {"gold", "F5D44A"}, {"coal", "2B2B2B"}, {"obsidian", "15101F"}, {"bedrock", "555555"}, {"netherrack", "6F3535"},
    };

    public static int of(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        for (String[] t : T) if (n.contains(t[0])) return Integer.parseInt(t[1], 16);
        return 0x9A9A9A;
    }
}
