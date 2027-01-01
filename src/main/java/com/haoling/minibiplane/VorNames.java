package com.haoling.minibiplane;

import net.minecraft.util.RandomSource;

import java.util.Set;

/** 航空路の地点名のような、ありそうでなさそうな日本語の名前を作る。ローマ字で 4〜5 文字。 */
public final class VorNames {
    /** 語の頭と、そのあとに来やすい音。多く書いた音ほど出やすい。 */
    private static final String[] HEAD = ("KA KA KA KI KU KO KO SA SA SHI SU SE SO TA TA TA CHI TSU TE TO TO NA NA NI NE NO HA HA HI FU HO HO "
            + "MA MA MI MI MU MO MO YA YA YU YO WA A A A I I U O O E SHO KYO RYU GO DA").split(" ");
    private static final String[] NEXT = ("KA KA KI KI KU KE KO SA SA SHI SE SO TA TA CHI TE TO TO NA NA NI NE NO HA HO "
            + "MA MA MI MI MU ME MO YA YU YO RA RA RI RI RU RE RO WA WA GA GE GI GO ZA ZU DA DO BA BE BU").split(" ");
    /** 名前に見えなかったり、意味が良くなかったり、ただの形容詞だったりするもの。 */
    private static final Set<String> BAD = Set.of("BAKA", "KUSO", "KUSAI", "UNKO", "UNCHI", "CHINKO", "MANKO", "SHINE", "SHINI", "SHINU", "SHITAI", "KASU", "KUZU", "GERO",
            "SHIRI", "CHICHI", "BUTA", "HAGE", "DEBU", "BUSU", "KASO", "TEKI", "CHIBU", "INPO", "INBU", "SEKI", "SEKKU", "KOROS", "KOROSU", "KIMOI", "AHOO", "YARO", "YARU",
            "OSOU", "HENTAI", "DOKU", "SATSU", "NIKUI", "ITAI", "TSUMI", "NOROI", "NORO", "HARAMI", "MARA", "CHIN", "KETSU", "KETSUA", "ETCHI", "SUKEBE", "ZAKO", "GOMI",
            "GOMIN", "DAME", "DARUI", "YABAI", "KOWAI", "KEGA", "JIKO", "TSUIRA", "OCHIRU", "OCHI", "HAKA", "HAKAI", "TABOO", "HITLER", "NAZI", "NIGA", "NIGRO", "KIKE", "FUKU", "SATAN",
            "KUTABA", "SEMEN", "HIME", "MUNE", "MOMO", "MOMU", "AREGA", "TAMA", "HOMO", "WAKI", "FUMEI", "FUSAI", "FUKO", "SHIMI", "HIRO", "SHIGO", "SHIGA",
            "MUDA", "YANI", "USOI", "TARE", "SHIWA", "WARU", "WARUI", "KUSA", "KUSAR", "YAMI", "YAMIN", "ONARA", "HARA", "HIGE", "NAMAI", "MAZUI", "NIGE", "NIGERU", "KOZUI", "TERO", "TERORI", "KOWA",
            "HAME", "CHINA", "MAKE", "KIRAI", "TSURAI", "SAMUI", "SEMAI", "TAKAI", "HIKUI", "NEMUI", "ATSUI", "OSOI", "KARAI", "AMAI", "KURAI", "FUTOI", "KAYUI", "HIDOI", "ZURUI", "ERAI");

    private VorNames() {
    }

    /** used に無い名前を作る。 */
    public static String create(RandomSource random, Set<String> used) {
        for (int i = 0; i < 1000; i++) {
            String name = word(random);
            if (!used.contains(name)) {
                return name;
            }
        }
        for (int n = 1; ; n++) {
            if (!used.contains("VOR" + n)) {
                return "VOR" + n;
            }
        }
    }

    private static String word(RandomSource random) {
        while (true) {
            String a = HEAD[random.nextInt(HEAD.length)], b = NEXT[random.nextInt(NEXT.length)], c = NEXT[random.nextInt(NEXT.length)];
            // SETO のような 2 音と、SAKAI・IGETA のような 3 音
            String name = a + b;
            int kind = random.nextInt(10);
            if (kind < 2) {
                name += "I";
            } else if (kind < 3) {
                name += "N";
            } else if (kind < 7) {
                name += c;
            }
            boolean repeated = a.equals(b) || b.equals(c) && name.endsWith(b + c);
            if (name.length() >= 4 && name.length() <= 5 && !repeated && !name.endsWith("II") && !BAD.contains(name)) {
                return name;
            }
        }
    }
}
