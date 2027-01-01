package com.xingmu.tv.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Client-side search intelligence for the aggregated MacCMS search:
 * - English <-> Chinese title association for popular movies / TV / anime
 * - initials search: pinyin initials of Chinese titles (hyrz -> 火影忍者) and
 *   English word initials / prefixes (op -> One Piece -> 海贼王, got -> Game of Thrones)
 * - fuzzy matching: punctuation / spacing normalisation, season suffix, subsequence typo tolerance
 *
 * Pure Java (no Android APIs) so it can be unit-tested on a desktop JVM.
 */
public final class SearchIntelligence {

    private SearchIntelligence() {
    }

    public static final int KIND_PRIMARY = 0;
    public static final int KIND_ALIAS = 1;
    public static final int KIND_FUZZY = 2;

    private static final int MAX_TERMS = 4;
    private static final int MAX_ALIASES = 2;

    private static final Pattern SEASON_SUFFIX = Pattern.compile(
            "(?i)\\s*(?:season\\s*\\d+|s\\d{1,2}|第[\\u4e00-\\u9fa5\\d]{1,4}[季部]|全\\d*集)\\s*$");

    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]");

    public static final class Term {
        public final String text;
        public final String norm;
        public final String compact;
        public final int kind;
        public final int weight;
        /** Query this term only while the site has fewer than this many hits (0 = always). */
        public final int minResults;

        Term(String text, int kind, int weight, int minResults) {
            this.text = text == null ? "" : text.trim();
            this.norm = normalize(this.text);
            this.compact = compact(this.norm);
            this.kind = kind;
            this.weight = weight;
            this.minResults = minResults;
        }

        public boolean isAlias() {
            return kind == KIND_ALIAS;
        }
    }

    private static final class KeyEntry {
        final String display;
        final String compact;
        final String[] zh;

        KeyEntry(String display, String compact, String[] zh) {
            this.display = display;
            this.compact = compact;
            this.zh = zh;
        }
    }

    private static final String PY_BORDERS = "阿芭擦搭蛾发噶哈击喀垃妈拿哦啪期然撒塔挖昔压匝";
    private static final String PY_LETTERS = "abcdefghjklmnopqrstwxyz";

    /** Characters outside GB2312 level-1 (not sorted by pinyin) with their true initials. */
    private static final Map<Character, Character> PY_OVERRIDE = new HashMap<>();

    static {
        PY_OVERRIDE.put('侏', 'z');
        PY_OVERRIDE.put('吒', 'z');
        PY_OVERRIDE.put('嬛', 'h');
        PY_OVERRIDE.put('宸', 'c');
        PY_OVERRIDE.put('崛', 'j');
        PY_OVERRIDE.put('浒', 'h');
        PY_OVERRIDE.put('琊', 'y');
        PY_OVERRIDE.put('禧', 'x');
        PY_OVERRIDE.put('芙', 'f');
        PY_OVERRIDE.put('蝙', 'b');
        PY_OVERRIDE.put('蝠', 'f');
        PY_OVERRIDE.put('霆', 't');
        PY_OVERRIDE.put('鱿', 'y');
        PY_OVERRIDE.put('鲨', 's');
        PY_OVERRIDE.put('飙', 'b');
    }

    // English variants (separated by ;) | Chinese titles (separated by |)
    private static final String[] DICT = {
            "avengers|复仇者联盟",
            "avengers endgame|复仇者联盟4：终局之战|复仇者联盟4",
            "avengers infinity war|复仇者联盟3：无限战争|复仇者联盟3",
            "iron man|钢铁侠",
            "captain america|美国队长",
            "thor|雷神",
            "thor ragnarok|雷神3：诸神黄昏|雷神3",
            "spider man;spiderman;spider-man|蜘蛛侠",
            "spider man no way home;spiderman no way home|蜘蛛侠：英雄无归|蜘蛛侠英雄无归",
            "batman|蝙蝠侠",
            "the batman|新蝙蝠侠",
            "superman|超人",
            "justice league|正义联盟",
            "wonder woman|神奇女侠",
            "aquaman|海王",
            "the flash|闪电侠",
            "shazam|雷霆沙赞",
            "black panther|黑豹",
            "black widow|黑寡妇",
            "doctor strange|奇异博士",
            "guardians of the galaxy|银河护卫队",
            "ant man;antman|蚁人",
            "captain marvel|惊奇队长",
            "avatar|阿凡达",
            "titanic|泰坦尼克号",
            "inception|盗梦空间",
            "interstellar|星际穿越",
            "the matrix;matrix|黑客帝国",
            "the dark knight|蝙蝠侠：黑暗骑士|黑暗骑士",
            "joker|小丑",
            "fast and furious;fast furious|速度与激情",
            "mission impossible|碟中谍",
            "james bond;007|007",
            "harry potter|哈利波特|哈利·波特",
            "fantastic beasts|神奇动物在哪里",
            "jurassic world|侏罗纪世界",
            "jurassic park|侏罗纪公园",
            "transformers|变形金刚",
            "the lord of the rings;lord of the rings|指环王|魔戒",
            "the hobbit|霍比特人",
            "pirates of the caribbean|加勒比海盗",
            "the lion king;lion king|狮子王",
            "frozen|冰雪奇缘",
            "moana|海洋奇缘",
            "finding nemo|海底总动员",
            "finding dory|海底总动员2",
            "toy story|玩具总动员",
            "coco|寻梦环游记",
            "zootopia|疯狂动物城",
            "inside out|头脑特工队",
            "kung fu panda|功夫熊猫",
            "how to train your dragon|驯龙高手",
            "minions|小黄人",
            "despicable me|神偷奶爸",
            "shrek|怪物史莱克",
            "madagascar|马达加斯加",
            "ice age|冰川时代",
            "the wandering earth;wandering earth|流浪地球",
            "wolf warrior|战狼",
            "nezha;ne zha|哪吒|哪吒之魔童降世|哪吒之魔童闹海",
            "creation of the gods|封神第一部",
            "the battle at lake changjin|长津湖",
            "hi mom|你好李焕英|你好，李焕英",
            "detective chinatown|唐人街探案",
            "goodbye mr loser|夏洛特烦恼",
            "the mermaid|美人鱼",
            "the godfather;godfather|教父",
            "pulp fiction|低俗小说",
            "fight club|搏击俱乐部",
            "forrest gump|阿甘正传",
            "the shawshank redemption;shawshank redemption|肖申克的救赎",
            "the truman show|楚门的世界",
            "the terminal|幸福终点站",
            "cast away|荒岛余生",
            "gladiator|角斗士",
            "top gun|壮志凌云",
            "top gun maverick|壮志凌云2：独行侠|壮志凌云2",
            "john wick|疾速追杀",
            "the hunger games|饥饿游戏",
            "twilight|暮光之城",
            "planet of the apes|猩球崛起",
            "godzilla|哥斯拉",
            "king kong|金刚",
            "pacific rim|环太平洋",
            "ready player one|头号玩家",
            "dune|沙丘",
            "oppenheimer|奥本海默",
            "barbie|芭比",
            "the prestige|致命魔术",
            "shutter island|禁闭岛",
            "tenet|信条",
            "venom|毒液",
            "deadpool|死侍",
            "x men;xmen|X战警",
            "wolverine|金刚狼",
            "logan|金刚狼3：殊死一战",
            "alice in wonderland|爱丽丝梦游仙境",
            "maleficent|沉睡魔咒",
            "beauty and the beast|美女与野兽",
            "aladdin|阿拉丁",
            "mulan|花木兰",
            "cinderella|灰姑娘",
            "tangled|魔发奇缘",
            "brave|勇敢传说",
            "big hero 6|超能陆战队",
            "ralph|无敌破坏王",
            "encanto|魔法满屋",
            "soul|心灵奇旅",
            "luca|夏日友晴天",
            "ratatouille|料理鼠王",
            "up|飞屋环游记",
            "wall e|机器人总动员",
            "cars|赛车总动员",
            "monsters inc|怪兽电力公司",
            "the incredibles|超人总动员",
            "elemental|疯狂元素城",
            "puss in boots|穿靴子的猫",
            "the secret life of pets|爱宠大机密",
            "star wars|星球大战",
            "alita battle angel|阿丽塔战斗天使",
            "the tomorrow war|明日之战",
            "the adam project|亚当计划",
            "free guy|失控玩家",
            "no time to die|007：无暇赴死",
            "black adam|黑亚当",
            "the battle at lake changjin 2|长津湖之水门桥",
            "full river red|满江红",
            "no more bets|孤注一掷",
            "lost in the stars|消失的她",
            "never say never|八角笼中",
            "meg 2|巨齿鲨2",
            "the meg|巨齿鲨",
            "the pig the snake and the pigeon|周处除三害",
            "successor|抓娃娃",
            "the volunteers|志愿军",
            "the volunteers to the war|志愿军：雄兵出击",
            "creation of the gods 2|封神第二部",
            "detective chinatown 3|唐人街探案3",
            "detective chinatown 2|唐人街探案2",
            "friends|老友记|六人行",
            "the big bang theory;big bang theory|生活大爆炸",
            "game of thrones|权力的游戏",
            "house of the dragon|龙之家族",
            "breaking bad|绝命毒师",
            "better call saul|风骚律师",
            "the walking dead|行尸走肉",
            "stranger things|怪奇物语",
            "the witcher|猎魔人",
            "the last of us|最后生还者",
            "money heist|纸钞屋",
            "squid game|鱿鱼游戏",
            "the crown|王冠",
            "sherlock|神探夏洛克",
            "doctor who|神秘博士",
            "westworld|西部世界",
            "lost|迷失",
            "prison break|越狱",
            "supernatural|邪恶力量",
            "vikings|维京传奇",
            "peaky blinders|浴血黑帮",
            "the boys|黑袍纠察队",
            "the mandalorian|曼达洛人",
            "the office|办公室",
            "how i met your mother|老爸老妈的浪漫史",
            "modern family|摩登家庭",
            "grey's anatomy|实习医生格蕾",
            "house md|豪斯医生",
            "the vampire diaries|吸血鬼日记",
            "riverdale|河谷镇",
            "dexter|嗜血法医",
            "homeland|国土安全",
            "succession|继承之战",
            "wednesday|星期三",
            "dark|暗黑",
            "the queen's gambit|后翼弃兵",
            "bridgerton|布里奇顿",
            "emily in paris|艾米丽在巴黎",
            "rick and morty|瑞克和莫蒂",
            "south park|南方公园",
            "naruto|火影忍者",
            "naruto shippuden|火影忍者疾风传",
            "one piece|海贼王|航海王",
            "bleach|死神",
            "fairy tail|妖精的尾巴",
            "dragon ball|龙珠",
            "dragon ball super|龙珠超",
            "dragon ball z|龙珠Z",
            "demon slayer;kimetsu no yaiba|鬼灭之刃",
            "attack on titan|进击的巨人",
            "jujutsu kaisen|咒术回战",
            "chainsaw man|电锯人",
            "spy x family|间谍过家家",
            "my hero academia|我的英雄学院",
            "hunter x hunter|全职猎人",
            "fullmetal alchemist|钢之炼金术师",
            "tokyo ghoul|东京食尸鬼",
            "one punch man|一拳超人",
            "sword art online|刀剑神域",
            "evangelion|新世纪福音战士|EVA",
            "gundam|高达",
            "detective conan;conan|名侦探柯南",
            "pokemon|宝可梦|精灵宝可梦",
            "doraemon|哆啦A梦",
            "crayon shin chan;crayon shinchan|蜡笔小新",
            "slam dunk|灌篮高手",
            "inuyasha|犬夜叉",
            "sailor moon|美少女战士",
            "cardcaptor sakura|魔卡少女樱",
            "gintama|银魂",
            "black clover|黑色四叶草",
            "blue lock|蓝色监狱",
            "oshi no ko|我推的孩子",
            "frieren|葬送的芙莉莲",
            "solo leveling|我独自升级",
            "your name|你的名字",
            "suzume|铃芽之旅",
            "weathering with you|天气之子",
            "howl's moving castle|哈尔的移动城堡",
            "spirited away|千与千寻",
            "princess mononoke|幽灵公主",
            "my neighbor totoro|龙猫",
            "ponyo|悬崖上的金鱼姬",
            "the wind rises|起风了",
            "grave of the fireflies|萤火虫之墓",
            "kiki's delivery service|魔女宅急便",
            "castle in the sky|天空之城",
            "the boy and the heron|你想活出怎样的人生",
            "crash landing on you|爱的迫降",
            "goblin|鬼怪",
            "descendants of the sun|太阳的后裔",
            "itaewon class|梨泰院Class",
            "vincenzo|黑道律师文森佐",
            "my love from the star|来自星星的你",
            "reply 1988|请回答1988",
            "hospital playlist|机智的医生生活",
            "the penthouse|顶楼",
            "signal|信号",
            "flower of evil|恶之花",
            "sweet home|甜蜜家园",
            "hellbound|地狱公使",
            "parasite|寄生虫",
            "train to busan|釜山行",
            "the glory|黑暗荣耀",
            "queen of tears|眼泪女王",
            "lovely runner|背着善宰跑",
            "a shop for killers|杀人者的购物中心",
            "moving|超异能族",
            "bloodhounds|猎犬",
            "alchemy of souls|还魂",
            "extraordinary attorney woo|非常律师禹英禑",
            "business proposal|社内相亲",
            "hometown cha cha cha|海岸村恰恰恰",
            "crash course in romance|浪漫速成班",
            "my demon|与恶魔有约",
            "king the land|欢迎来到王之国",
            "the untamed;untamed|陈情令",
            "love like the galaxy|星汉灿烂",
            "nirvana in fire|琅琊榜",
            "joy of life|庆余年",
            "empresses in the palace|甄嬛传",
            "story of yanxi palace|延禧攻略",
            "eternal love|三生三世十里桃花",
            "ashes of love|香蜜沉沉烬如霜",
            "love and redemption|琉璃",
            "the rise of phoenixes|扶摇",
            "princess agents|楚乔传",
            "goodbye my princess|东宫",
            "love and destiny|宸汐缘",
            "word of honor|山河令",
            "heaven official's blessing|天官赐福",
            "mo dao zu shi|魔道祖师",
            "blossoms shanghai|繁花",
            "the long season|漫长的季节",
            "reset|开端",
            "the bad kids|隐秘的角落",
            "mysterious lotus casebook|莲花楼",
            "love between fairy and devil|苍兰诀",
            "the starry love|星落凝成糖",
            "till the end of the moon|长月烬明",
            "lost you forever|长相思",
            "the double|墨雨云间",
            "hidden love|偷偷藏不住",
            "when i fly towards you|当我飞奔向你",
            "the love you give me|你给我的喜欢",
            "love is sweet|半是蜜糖半是伤",
            "you are my glory|你是我的荣耀",
            "the king's avatar|全职高手",
            "the legend of condor heroes|射雕英雄传",
            "return of the condor heroes|神雕侠侣",
            "demigods and semidevils|天龙八部",
            "the smiling proud wanderer|笑傲江湖",
            "journey to the west|西游记",
            "dream of the red chamber|红楼梦",
            "romance of the three kingdoms|三国演义",
            "water margin|水浒传",
            "investiture of the gods|封神榜",
            "black myth wukong|黑神话悟空",
            "big fish and begonia|大鱼海棠",
            "white snake|白蛇",
            "green snake|青蛇",
            "jiang ziya|姜子牙",
            "monkey king|孙悟空",
            "pleasant goat|喜羊羊与灰太狼",
            "boonie bears|熊出没",
            "super wings|超级飞侠",
            "peppa pig|小猪佩奇",
            "paw patrol|汪汪队立大功",
            "tom and jerry|猫和老鼠",
            "spongebob|海绵宝宝"
    };

    /**
     * Possible pinyin initials for every Chinese character used by the dictionary, encoded as
     * "char + initial letters". Generated from pinyin-data (Unihan readings), so polyphonic
     * characters expose every possible initial (e.g. 传 -> c / z, 长 -> z / c).
     */
    private static final String PY_CHAR_LETTERS =
            "一y丁dz三s上s不bf与y丑c世s丘q东d丝s中z主z丽l义y之z乐ly乔q习x了l争z二e云y亚y京j亲q人r仇cqj仙x代d令l传cz伤s低d住z佐z余ytx你n佩p使s侍s侏z侠x侣l侦z便bp俗s信xs俱j偷t" +
            "傲a元y光g克k全q八b公g六l兰l兵b具j兽s内nr军j冠g冰bn凌l凝n凡f出c击j刀d刃r划hg刚g利l到d剑j力l办b功g加j动d勇y勒l医y十s千q升s半bp南n博b卡kq卫w叉c友y发f变b可kg史s叶yx号" +
            "hx司sc名m后h向x吒z吸x员y周z命m和h咒z哆dcz哈hts哥g哪n唐t啦l善s喜xc嗜s器q四s回h园yw国g土tdc在z地d坏hp坦t城c域y堡bp塔td境j墓m墨m士s壮z处c复f夏xj夜y大dt天t太t夫f" +
            "失sy头t奇qjay奔bf奥ay女nr奶n她tjc好h如r妇f妈m妖yj姑g姜j姬jy娃wg娘n嬛hxq子z字z孙s季j孤g学x孩h宅zcd安a官g宝b实s宠c客kq室s宫g宰z害h家jg宸c寄j密m察c寡g寻x封fb射" +
            "sy小x少s尔e尸s尼n尾wy局j屋w山s岛d岸a崖y崛jy川c工g巨jq巴b布b师s帝d帮b常c平pb年n幸xn幽y庆q底d度dz庭t延y开k异y弃q归g当d形x影y律l心x忍r志z怎z思s急j怪g总z恰q恶ew恼n悟" +
            "w悬x情q惊jl想x愿y戏xh成c我w戒j战z手s扶fp承cz抓z护h拉l拳q指z探tx控kq推t掷z搏b摇y摩m攻g敌dh救j教j敢g文w斗dz料l斯s新x方fpw旅l族zsc无wm日r时s明m昏h星x是st晴q智z暇" +
            "xj暗a暮m曼m最zc月yr有yw期qj木m本b术sz机jw杀s权q李l村c条t来l柯k样y格glh桃tz案a桥q梦m梨l棠t森s楚c楼l榜bp樱y欢h正z死s殊s毒d比bp气q水s汉h汐x江j汪wh沉c沙s没m河h法f" +
            "波b注z泪l泰t洋yx洛l津j活hg流l浒hx浪l浴y海h消x液ys游yl湖h满m演y漫m激j灌gh火h灭m灰h灵l灿c炸z点d炼l烂l烦f烬j焕h熊x爆b爱a父f爸b牙y物w特t犬q狂kj独d狮s狱y狼lh猎lxq猩x" +
            "猪z猫m王wy玩w环h珠z班b球q琅l理l琉l琊y瑞r璃l甄zj甘gh甜t生s申s电d界j略l疯f疾j登d白b的d监j盗d盟m相x眼yw着z睡s破p碟ds社s祖zj神s禁j福f禑w禧x禹y秘mb移yc空k穿cy立lw站z" +
            "童tz端d笑x笔b第d笼l答d篮l米m精jq糖t素s繁fp纠j红hg约y级j纪j纸z终z给gj绝j继j维w绵m缘y罗l羊y美m翼y耀y老l者z职z联l肉r肖x背b能ntx脑n自z致z航h色s艾ay节j芙f芭bp花h芽y苍" +
            "c英y草cz荒hk荣r莉lc莫m莱l莲l萤y落l葬z蒂d蓝l蕾l藏cz虫ch蚁y蛇sytc蛛z蜘z蜜m蜡lqzj蝙bp蝠f血x行xh街j袍pb裔y西x角jlg警j计j记j诀j话h语y说sy请q诸z谍d谷gly豪h豹b购g" +
            "贼z赎s赐c赛s赞z走z赴f起q超ct越yh跑pb车cj达dt过g迎y还hf进j迫p迷m追zdt送s速s道d邪xys部bp里l野ys量l金j釜f钞c钢g铁t铃l银y锯j镇z长zc门m闪s闭b间j闹n队d阳y阿ae际j陆l" +
            "陈c降jx限xw院y除czs隐y雄x雕d雨y雪x雷l霆t霍hs霜s青qj非f靴x音y顶d顿d风f飞f食sy饥j饿e香x马m驯x骑q骚s高g鬼g魂h魔m鱼y鱿y鲨s黄h黎l黑h默m鼠s齿c龙l";

    private static final Map<Character, String> PY_CHARS = new HashMap<>();

    static {
        int i = 0;
        while (i < PY_CHAR_LETTERS.length()) {
            char c = PY_CHAR_LETTERS.charAt(i);
            i++;
            int start = i;
            while (i < PY_CHAR_LETTERS.length() && PY_CHAR_LETTERS.charAt(i) >= 'a' && PY_CHAR_LETTERS.charAt(i) <= 'z') {
                i++;
            }
            if (i > start) PY_CHARS.put(c, PY_CHAR_LETTERS.substring(start, i));
        }
    }

    private static final List<KeyEntry> EN_KEYS = new ArrayList<>();
    /** compact english key -> chinese titles */
    private static final Map<String, List<String>> EN_LOOKUP = new HashMap<>();
    /** compact chinese title -> english keys (original case for display) */
    private static final Map<String, List<String>> ZH_TO_EN = new HashMap<>();
    /** initials -> chinese titles (both English word initials and Chinese pinyin initials) */
    private static final Map<String, List<String>> INITIALS = new LinkedHashMap<>();

    static {
        for (String line : DICT) {
            if (line == null) continue;
            String[] parts = line.split("\\|");
            if (parts.length < 2) continue;
            String[] enKeys = parts[0].split(";");
            List<String> zhList = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                String z = parts[i].trim();
                if (!z.isEmpty() && !zhList.contains(z)) zhList.add(z);
            }
            if (zhList.isEmpty()) continue;
            String[] zh = zhList.toArray(new String[0]);
            for (String en : enKeys) {
                String e = en.trim();
                if (e.isEmpty()) continue;
                String enCompact = compact(normalize(e));
                if (enCompact.isEmpty()) continue;
                EN_KEYS.add(new KeyEntry(e, enCompact, zh));
                addAll(EN_LOOKUP, enCompact, zh);
                String enInitials = englishInitials(e);
                if (enInitials.length() >= 2) addAll(INITIALS, enInitials, zh);
            }
            for (String z : zh) {
                String zCompact = compact(normalize(z));
                if (zCompact.isEmpty()) continue;
                List<String> ens = ZH_TO_EN.get(zCompact);
                if (ens == null) {
                    ens = new ArrayList<>();
                    ZH_TO_EN.put(zCompact, ens);
                }
                for (String en : enKeys) {
                    String e = en.trim();
                    if (!e.isEmpty() && !containsIgnoreCase(ens, e)) ens.add(e);
                }
                // "复仇者联盟4：终局之战" should also be reachable by "复仇者联盟4"
                String shortZ = shortZhTitle(z);
                if (shortZ != null) {
                    String sKey = compact(normalize(shortZ));
                    if (!sKey.isEmpty() && !sKey.equals(zCompact)) {
                        List<String> shortEns = ZH_TO_EN.get(sKey);
                        if (shortEns == null) {
                            shortEns = new ArrayList<>();
                            ZH_TO_EN.put(sKey, shortEns);
                        }
                        for (String en : enKeys) {
                            String e = en.trim();
                            if (!e.isEmpty() && !containsIgnoreCase(shortEns, e)) shortEns.add(e);
                        }
                    }
                }
                for (String initials : initialCombos(z, 16)) {
                    if (initials.length() >= 2) addAll(INITIALS, initials, new String[]{z});
                }
            }
        }
    }

    private static String shortZhTitle(String alias) {
        if (alias == null) return null;
        int cut = -1;
        for (int i = 0; i < alias.length(); i++) {
            char c = alias.charAt(i);
            if (c == '：' || c == ':' || c == '·' || c == '（' || c == '(') {
                cut = i;
                break;
            }
        }
        if (cut < 2) return null;
        String prefix = alias.substring(0, cut).trim();
        return prefix.length() >= 2 ? prefix : null;
    }

    private static void addAll(Map<String, List<String>> map, String key, String[] values) {
        List<String> list = map.get(key);
        if (list == null) {
            list = new ArrayList<>();
            map.put(key, list);
        }
        for (String v : values) {
            if (v != null && !v.isEmpty() && !list.contains(v)) list.add(v);
        }
    }

    private static boolean containsIgnoreCase(List<String> list, String value) {
        for (String s : list) {
            if (s.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Text normalisation
    // ---------------------------------------------------------------------------------------------

    /** Lowercase, full-width -> half-width, punctuation/symbols -> spaces, collapsed whitespace. */
    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean lastSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xFF01 && c <= 0xFF5E) c = (char) (c - 0xFEE0);
            if (c == 0x3000) c = ' ';
            if (c == '\'' || c == '’' || c == '‘') continue;
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
                lastSpace = false;
            } else {
                if (!lastSpace) {
                    sb.append(' ');
                    lastSpace = true;
                }
            }
        }
        int len = sb.length();
        while (len > 0 && sb.charAt(len - 1) == ' ') len--;
        return sb.substring(0, len);
    }

    public static String compact(String normalized) {
        if (normalized == null) return "";
        StringBuilder sb = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c != ' ') sb.append(c);
        }
        return sb.toString();
    }

    private static boolean containsCjk(String s) {
        return s != null && CJK_PATTERN.matcher(s).find();
    }

    private static String stripSeason(String norm) {
        if (norm == null || norm.isEmpty()) return "";
        String base = SEASON_SUFFIX.matcher(norm).replaceFirst("").trim();
        return base;
    }

    // ---------------------------------------------------------------------------------------------
    // Initials
    // ---------------------------------------------------------------------------------------------

    private static char initialOf(char c) {
        Character o = PY_OVERRIDE.get(c);
        if (o != null) return o;
        if (c < 0x4E00 || c > 0x9FFF) return 0;
        try {
            byte[] b = String.valueOf(c).getBytes("GBK");
            if (b.length != 2) return 0;
            int code = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
            // Only GB2312 level-1 characters are ordered by pinyin reliably.
            if (code < 0xB0A1 || code > 0xD7F9) return 0;
            int idx = -1;
            for (int i = 0; i < PY_BORDERS.length(); i++) {
                byte[] bb = String.valueOf(PY_BORDERS.charAt(i)).getBytes("GBK");
                int bc = ((bb[0] & 0xFF) << 8) | (bb[1] & 0xFF);
                if (code >= bc) idx = i;
                else break;
            }
            return idx >= 0 ? PY_LETTERS.charAt(idx) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** All possible initial letters for one character (polyphonic chars expose several). */
    private static String initialOptions(char c) {
        String letters = PY_CHARS.get(c);
        if (letters != null && !letters.isEmpty()) return letters;
        char one = initialOf(c);
        return one == 0 ? "" : String.valueOf(one);
    }

    /** All initial combinations of a CJK title, capped to keep the index small. */
    public static List<String> initialCombos(String s, int max) {
        List<String> results = new ArrayList<>();
        if (s == null || s.isEmpty()) return results;
        results.add("");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x4E00 || c > 0x9FFF) continue;
            String opts = initialOptions(c);
            if (opts.isEmpty()) continue;
            List<String> next = new ArrayList<>();
            for (String prefix : results) {
                for (int k = 0; k < opts.length(); k++) {
                    if (next.size() >= max) break;
                    next.add(prefix + opts.charAt(k));
                }
                if (next.size() >= max) break;
            }
            results = next;
            if (results.isEmpty()) break;
        }
        return results;
    }

    /** Pinyin initials for CJK characters, skipping anything non-Chinese. */
    public static String cjkInitials(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) {
                String opts = initialOptions(c);
                if (!opts.isEmpty()) sb.append(opts.charAt(0));
            }
        }
        return sb.toString();
    }

    /** Word initials of an English phrase, e.g. "Game of Thrones" -> "got". */
    public static String englishInitials(String s) {
        String norm = normalize(s);
        if (norm.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String w : norm.split(" ")) {
            if (w.isEmpty()) continue;
            char c = w.charAt(0);
            if (c >= 'a' && c <= 'z') sb.append(c);
        }
        return sb.toString();
    }

    /** Initials used for fuzzy ranking of a result title. */
    public static String titleInitials(String title) {
        if (title == null) return "";
        if (containsCjk(title)) return cjkInitials(title);
        return englishInitials(title);
    }

    // ---------------------------------------------------------------------------------------------
    // Query expansion
    // ---------------------------------------------------------------------------------------------

    public static List<Term> buildTerms(String rawKeyword) {
        List<Term> out = new ArrayList<>();
        if (rawKeyword == null) return out;
        String trimmed = rawKeyword.trim();
        String norm = normalize(trimmed);
        String compactNorm = compact(norm);
        if (compactNorm.isEmpty()) return out;
        boolean cjk = containsCjk(trimmed);

        LinkedHashMap<String, Term> map = new LinkedHashMap<>();
        if (!cjk) {
            List<String> zhAliases = new ArrayList<>();
            Set<String> usedKeys = new LinkedHashSet<>();

            // 1) exact English key (also singular form)
            collectZh(zhAliases, EN_LOOKUP.get(compactNorm));
            if (zhAliases.isEmpty() && compactNorm.length() > 3 && compactNorm.endsWith("s")) {
                collectZh(zhAliases, EN_LOOKUP.get(compactNorm.substring(0, compactNorm.length() - 1)));
            }
            String base = stripSeason(norm);
            String baseCompact = compact(base);
            if (baseCompact.length() >= 2 && !baseCompact.equals(compactNorm)) {
                collectZh(zhAliases, EN_LOOKUP.get(baseCompact));
            }

            // 2) phrase prefixes for long English titles: "harry potter and the ..." -> harry potter
            if (zhAliases.isEmpty()) {
                String[] words = norm.split(" ");
                if (words.length >= 2) {
                    for (int n = Math.min(4, words.length - 1); n >= 1; n--) {
                        StringBuilder phrase = new StringBuilder();
                        for (int i = 0; i < n; i++) {
                            if (i > 0) phrase.append(' ');
                            phrase.append(words[i]);
                        }
                        String pc = compact(phrase.toString());
                        if (pc.length() < 3) continue;
                        List<String> found = EN_LOOKUP.get(pc);
                        if (found != null && !found.isEmpty()) {
                            collectZh(zhAliases, found);
                            break;
                        }
                    }
                }
            }

            // 3) initials (op -> one piece, got -> game of thrones, hyrz -> 火影忍者)
            //    then typo correction for long English words, then English key prefix (av -> avatar / avengers)
            if (compactNorm.length() >= 2) {
                String initKey = compactNorm;
                if (!INITIALS.containsKey(initKey)) {
                    String noDigits = initKey.replaceAll("\\d+$", "");
                    if (!noDigits.isEmpty() && !noDigits.equals(initKey)) initKey = noDigits;
                }
                boolean exactInitials = INITIALS.containsKey(initKey);
                if (exactInitials) {
                    // 3a. exact initials (op -> One Piece, got -> Game of Thrones)
                    if (zhAliases.size() < MAX_ALIASES) {
                        collectZh(zhAliases, INITIALS.get(initKey));
                    }
                } else {
                    // 3b. prefix initials (hyrz -> 火影忍者 / 火影忍者疾风传)
                    for (Map.Entry<String, List<String>> e : INITIALS.entrySet()) {
                        if (e.getKey().length() > initKey.length() && e.getKey().startsWith(initKey)) {
                            int before = zhAliases.size();
                            collectZh(zhAliases, e.getValue());
                            if (zhAliases.size() > before && zhAliases.size() >= MAX_ALIASES) break;
                        }
                    }
                }
                // 3c. English key prefix (av -> avatar / avengers)
                if (zhAliases.size() < MAX_ALIASES) {
                    List<KeyEntry> prefixMatches = new ArrayList<>();
                    for (KeyEntry k : EN_KEYS) {
                        if (k.compact.startsWith(compactNorm) && !usedKeys.contains(k.compact)) {
                            prefixMatches.add(k);
                        }
                    }
                    Collections.sort(prefixMatches, new Comparator<KeyEntry>() {
                        @Override
                        public int compare(KeyEntry a, KeyEntry b) {
                            int c = Integer.compare(a.compact.length(), b.compact.length());
                            if (c != 0) return c;
                            return a.compact.compareTo(b.compact);
                        }
                    });
                    int taken = 0;
                    for (KeyEntry k : prefixMatches) {
                        if (taken >= 2 || zhAliases.size() >= MAX_ALIASES) break;
                        usedKeys.add(k.compact);
                        int before = zhAliases.size();
                        collectZh(zhAliases, EN_LOOKUP.get(k.compact));
                        if (zhAliases.size() > before) taken++;
                    }
                }
            }

            // 4) typo tolerance for longer English words: avengrs -> avengers, intersteller -> interstellar
            if (zhAliases.isEmpty() && compactNorm.length() >= 5) {
                final Map<String, Integer> dist = new HashMap<>();
                final List<String> keys = new ArrayList<>();
                for (KeyEntry k : EN_KEYS) {
                    if (k.compact.equals(compactNorm)) continue;
                    if (Math.abs(k.compact.length() - compactNorm.length()) > 2) continue;
                    int d = editDistance(compactNorm, k.compact, 2);
                    if (d >= 0 && !keys.contains(k.compact)) {
                        keys.add(k.compact);
                        dist.put(k.compact, d);
                    }
                }
                Collections.sort(keys, new Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        int c = Integer.compare(dist.get(a), dist.get(b));
                        if (c != 0) return c;
                        return a.compareTo(b);
                    }
                });
                for (String key : keys) {
                    if (zhAliases.size() >= MAX_ALIASES) break;
                    collectZh(zhAliases, EN_LOOKUP.get(key));
                }
            }
            // put direct aliases in front (they were collected first)
            int aliasCount = 0;
            for (String z : zhAliases) {
                if (aliasCount >= MAX_ALIASES) break;
                putTerm(map, new Term(z, KIND_ALIAS, 95, 0));
                aliasCount++;
            }

            // original keyword always queried
            putTerm(map, new Term(trimmed, KIND_PRIMARY, 100, 0));

            // fuzzy variants
            if (!norm.equals(trimmed.toLowerCase(Locale.ROOT)) && norm.length() >= 2) {
                putTerm(map, new Term(norm, KIND_FUZZY, 85, 3));
            }
            if (baseCompact.length() >= 2 && !baseCompact.equals(compactNorm)) {
                putTerm(map, new Term(base, KIND_FUZZY, 80, 3));
            }
            if (compactNorm.length() >= 4 && norm.indexOf(' ') >= 0) {
                putTerm(map, new Term(compactNorm, KIND_FUZZY, 75, 3));
            }
        } else {
            // original Chinese keyword first
            putTerm(map, new Term(trimmed, KIND_PRIMARY, 100, 0));

            // Chinese -> English association (low priority: only when primary yields few results)
            List<String> ens = new ArrayList<>();
            collectZh(ens, ZH_TO_EN.get(compactNorm));
            String base = stripSeason(norm);
            String baseCompact = compact(base);
            if (baseCompact.length() >= 2 && !baseCompact.equals(compactNorm)) {
                collectZh(ens, ZH_TO_EN.get(baseCompact));
            }
            int aliasCount = 0;
            for (String en : ens) {
                if (aliasCount >= 1) break;
                putTerm(map, new Term(en, KIND_ALIAS, 85, 4));
                aliasCount++;
            }

            // fuzzy variants: compact (spaces removed) and season-stripped title
            if (baseCompact.length() >= 2 && !baseCompact.equals(compactNorm)) {
                putTerm(map, new Term(base, KIND_FUZZY, 80, 3));
            }
            if (!compactNorm.equals(norm) && compactNorm.length() >= 2) {
                putTerm(map, new Term(compactNorm, KIND_FUZZY, 85, 3));
            }
            // long CJK title without spaces: prefix fallback e.g. 复仇者联盟终局之战 -> 复仇者联盟
            String cjkOnly = cjkOnly(trimmed);
            if (aliasCount == 0 && cjkOnly.length() >= 5) {
                putTerm(map, new Term(cjkOnly.substring(0, 4), KIND_FUZZY, 70, 4));
            }
        }

        for (Term t : map.values()) {
            if (t.compact.isEmpty()) continue;
            if (out.size() >= MAX_TERMS) break;
            out.add(t);
        }
        return out;
    }

    private static void putTerm(LinkedHashMap<String, Term> map, Term t) {
        if (t.compact.isEmpty()) return;
        if (!map.containsKey(t.compact)) map.put(t.compact, t);
    }

    private static void collectZh(List<String> into, List<String> values) {
        if (values == null) return;
        for (String v : values) {
            if (v != null && !v.isEmpty() && !into.contains(v)) into.add(v);
        }
    }

    private static String cjkOnly(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) sb.append(c);
        }
        return sb.toString();
    }

    /** Short human-readable association label, e.g. naruto -> "火影忍者", 海贼王 -> "one piece". */
    public static String relatedLabel(String rawKeyword) {
        List<Term> terms = buildTerms(rawKeyword);
        List<String> labels = new ArrayList<>();
        for (Term t : terms) {
            if (t.kind != KIND_ALIAS) continue;
            String label = containsCjk(t.text) ? t.text : capitalizeWords(t.text);
            if (!labels.contains(label)) labels.add(label);
            if (labels.size() >= 2) break;
        }
        if (labels.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(labels.get(i));
        }
        return sb.toString();
    }

    private static String capitalizeWords(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean start = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') {
                sb.append(c);
                start = true;
            } else if (start) {
                sb.append(Character.toUpperCase(c));
                start = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------------------------------------
    // Relevance scoring
    // ---------------------------------------------------------------------------------------------

    public static int scoreTitle(String title, List<Term> terms, String rawQuery) {
        if (title == null || title.isEmpty() || terms == null) return 0;
        String tc = compact(normalize(title));
        if (tc.isEmpty()) return 0;
        int best = 0;
        for (Term t : terms) {
            if (t.compact.isEmpty()) continue;
            int m = 0;
            if (tc.equals(t.compact)) {
                m = 1000;
            } else if (tc.startsWith(t.compact)) {
                m = 760;
            } else if (tc.contains(t.compact)) {
                m = 560;
            } else if (t.kind == KIND_PRIMARY && t.compact.length() >= 3 && isSubsequence(t.compact, tc)) {
                m = 260;
            }
            if (m > 0) {
                int score = m + t.weight;
                if (score > best) best = score;
            }
        }
        if (rawQuery != null && !containsCjk(rawQuery)) {
            String qc = compact(normalize(rawQuery));
            if (qc.length() >= 2) {
                if (containsCjk(title)) {
                    for (String initials : initialCombos(title, 8)) {
                        if (initials.length() < 2) continue;
                        if (initials.equals(qc)) {
                            best = Math.max(best, 1100);
                            break;
                        } else if (initials.startsWith(qc)) {
                            best = Math.max(best, 900);
                        }
                    }
                } else {
                    String initials = englishInitials(title);
                    if (!initials.isEmpty()) {
                        if (initials.equals(qc)) best = Math.max(best, 1100);
                        else if (initials.startsWith(qc)) best = Math.max(best, 900);
                    }
                }
            }
            if (qc.length() >= 5) {
                int d = editDistance(qc, tc, 2);
                if (d == 0) {
                    best = Math.max(best, 1080);
                } else if (d > 0) {
                    best = Math.max(best, 760 - d * 60);
                }
            }
        }
        return best;
    }

    /** Bounded Levenshtein distance; returns -1 when the distance exceeds max. */
    private static int editDistance(String a, String b, int max) {
        if (a == null || b == null) return -1;
        int la = a.length();
        int lb = b.length();
        if (Math.abs(la - lb) > max) return -1;
        int[] prev = new int[lb + 1];
        int[] cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= lb; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                cur[j] = v;
                if (v < rowMin) rowMin = v;
            }
            if (rowMin > max) return -1;
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[lb] <= max ? prev[lb] : -1;
    }

    private static boolean isSubsequence(String needle, String haystack) {
        if (needle.length() > haystack.length()) return false;
        int j = 0;
        for (int i = 0; i < haystack.length() && j < needle.length(); i++) {
            if (haystack.charAt(i) == needle.charAt(j)) j++;
        }
        return j == needle.length();
    }
}
