package io.dsh.smartalbum;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Maps the bundled English image-label taxonomy to Chinese search words.
 * The raw ML Kit labels stay available for English queries; this table makes Chinese searches
 * such as 火锅 / 海边 / 猫 / 发票 work without any network translation.
 */
public final class LabelDictionary {
    private static final Map<String, String[]> ZH_BY_EN = new HashMap<>();
    private static final Map<String, String> CANONICAL_DISPLAY = new HashMap<>();
    private static final Map<String, String[]> ZH_BY_COMPACT = new HashMap<>();
    private static final Map<String, String> CANONICAL_BY_COMPACT = new HashMap<>();

    static {
        // People
        put("Person", "人物|人像|肖像");
        put("People", "人物|人像|肖像");
        put("Portrait", "人像|肖像|头像|写真");
        put("Photography", "摄影|照片");
        put("Selfie", "自拍|自拍照");
        put("Smile", "微笑|笑容|笑脸");
        put("Face", "脸|面部|脸蛋");
        put("Hairstyle", "发型|头发");
        put("Beard", "胡子|胡须");
        put("Eyewear", "眼镜");
        put("Sunglasses", "墨镜|太阳镜");
        put("Glasses", "眼镜");
        put("Hat", "帽子");
        put("Helmet", "头盔");
        put("Wedding", "婚礼|结婚");
        put("Bride", "新娘");
        put("Groom", "新郎");
        put("Child", "儿童|孩子|小孩");
        put("Baby", "婴儿|宝宝|婴儿照");
        put("Infant", "婴儿|宝宝");
        put("Boy", "男孩|男孩儿");
        put("Girl", "女孩|女孩儿");
        put("Man", "男人|男性");
        put("Woman", "女人|女性");
        put("Clothing", "衣服|服装|穿搭");
        put("Dress", "连衣裙|裙子");
        put("Shirt", "衬衫|上衣");
        put("T-shirt", "T恤");
        put("Jeans", "牛仔裤");
        put("Suit", "西装|套装");
        put("Footwear", "鞋|鞋子");
        put("Shoe", "鞋|鞋子");
        put("Sneakers", "运动鞋|球鞋");
        put("Boot", "靴子");
        put("Hand", "手");
        put("Finger", "手指");
        put("Arm", "手臂");
        put("Leg", "腿");
        put("Muscle", "肌肉");
        put("Tattoo", "纹身");
        put("Makeover", "美妆|化妆");
        put("Lipstick", "口红");
        put("Nail", "美甲|指甲");

        // Nature and scenery
        put("Nature", "自然|大自然");
        put("Landscape", "风景|风光|景色|山水");
        put("Sky", "天空|蓝天");
        put("Cloud", "云|云朵|白云");
        put("Blue sky", "蓝天|晴空");
        put("Sunset", "日落|夕阳|晚霞");
        put("Sunrise", "日出|朝霞");
        put("Sun", "太阳|阳光");
        put("Moon", "月亮|明月");
        put("Night sky", "夜空|星空");
        put("Star", "星星|星空");
        put("Water", "水|水面");
        put("Sea", "海|大海|海洋");
        put("Ocean", "海洋|大海");
        put("Beach", "沙滩|海滩|海边");
        put("Coast", "海岸|海边");
        put("Wave", "海浪|波浪");
        put("Lake", "湖|湖泊|湖边");
        put("River", "河|河流|江");
        put("Waterfall", "瀑布");
        put("Mountain", "山|山峰|山脉|登山");
        put("Hill", "小山|山丘");
        put("Valley", "山谷|峡谷");
        put("Forest", "森林|树林");
        put("Tree", "树|树木|大树");
        put("Plant", "植物|绿植");
        put("Grass", "草|草地|草坪");
        put("Flower", "花|花朵|鲜花");
        put("Garden", "花园|花园里");
        put("Park", "公园");
        put("Desert", "沙漠|荒漠");
        put("Snow", "雪|雪景|下雪");
        put("Ice", "冰|冰块");
        put("Winter", "冬天|冬季");
        put("Spring", "春天|春季");
        put("Summer", "夏天|夏季");
        put("Autumn", "秋天|秋季");
        put("Leaf", "树叶|叶子|落叶");
        put("Horizon", "地平线|天际线");
        put("Island", "岛|岛屿|海岛");
        put("Cloudscape", "云海|云景");

        // Animals
        put("Animal", "动物");
        put("Wildlife", "野生动物|动物");
        put("Bird", "鸟|小鸟|飞鸟");
        put("Mammal", "哺乳动物");
        put("Dog", "狗|狗狗|小狗|犬");
        put("Puppy", "小狗|幼犬");
        put("Cat", "猫|猫咪|小猫|喵");
        put("Kitten", "小猫|猫咪|幼猫");
        put("Pet", "宠物");
        put("Horse", "马|小马");
        put("Cattle", "牛|黄牛|水牛");
        put("Cow", "奶牛|牛");
        put("Sheep", "羊|绵羊");
        put("Goat", "山羊");
        put("Pig", "猪|小猪");
        put("Lion", "狮子");
        put("Tiger", "老虎|虎");
        put("Bear", "熊|小熊");
        put("Panda", "熊猫|大熊猫");
        put("Elephant", "大象|象");
        put("Monkey", "猴子|猴");
        put("Fish", "鱼|鱼儿");
        put("Goldfish", "金鱼");
        put("Insect", "昆虫|虫子");
        put("Butterfly", "蝴蝶");
        put("Bee", "蜜蜂");
        put("Spider", "蜘蛛");
        put("Reptile", "爬行动物");
        put("Snake", "蛇");
        put("Lizard", "蜥蜴");
        put("Frog", "青蛙|蛙");
        put("Turtle", "乌龟|海龟");
        put("Penguin", "企鹅");
        put("Duck", "鸭子|鸭");
        put("Chicken", "鸡|小鸡");
        put("Rooster", "公鸡");
        put("Swan", "天鹅");
        put("Owl", "猫头鹰");
        put("Eagle", "老鹰|鹰");
        put("Parrot", "鹦鹉");
        put("Rabbit", "兔|兔子|小兔");
        put("Hamster", "仓鼠");
        put("Mouse", "老鼠|鼠");
        put("Squirrel", "松鼠");
        put("Deer", "鹿|小鹿");
        put("Giraffe", "长颈鹿");
        put("Zebra", "斑马");
        put("Whale", "鲸鱼|鲸");
        put("Dolphin", "海豚");
        put("Shark", "鲨鱼");

        // Food and drink
        put("Food", "食物|美食|吃的");
        put("Dish", "菜|菜肴|菜品|一道菜");
        put("Cuisine", "美食|菜肴|菜系");
        put("Meal", "餐|用餐|饭菜|一顿饭");
        put("Fast food", "快餐|汉堡薯条");
        put("Junk food", "零食|垃圾食品");
        put("Snack", "零食|小吃|点心");
        put("Dessert", "甜点|甜品");
        put("Cake", "蛋糕");
        put("Ice cream", "冰淇淋|雪糕");
        put("Pastry", "糕点|酥皮点心");
        put("Baked goods", "烘焙|面包点心");
        put("Bread", "面包");
        put("Toast", "吐司|烤面包");
        put("Sandwich", "三明治");
        put("Hamburger", "汉堡|汉堡包");
        put("Cheeseburger", "芝士汉堡|汉堡");
        put("Pizza", "披萨|比萨");
        put("Pasta", "意大利面|意面");
        put("Noodle", "面条|面");
        put("Rice", "米饭|大米|饭");
        put("Sushi", "寿司");
        put("Seafood", "海鲜|水产");
        put("Meat", "肉|肉类");
        put("Steak", "牛排|肉排");
        put("Fried food", "油炸食品|炸物");
        put("French fries", "薯条");
        put("Potato", "土豆|马铃薯");
        put("Vegetable", "蔬菜|青菜");
        put("Fruit", "水果");
        put("Apple", "苹果");
        put("Banana", "香蕉");
        put("Orange", "橙子|橘子");
        put("Strawberry", "草莓");
        put("Grape", "葡萄");
        put("Watermelon", "西瓜");
        put("Salad", "沙拉|色拉");
        put("Soup", "汤|羹|汤水");
        put("Stew", "炖菜|炖肉|煲");
        put("Hot pot", "火锅|涮锅");
        put("Barbecue", "烧烤|烤肉");
        put("Grill", "烤架|烧烤");
        put("Drink", "饮料|饮品|喝的");
        put("Beverage", "饮料|饮品");
        put("Coffee", "咖啡");
        put("Tea", "茶|喝茶|茶水");
        put("Milk", "牛奶|奶");
        put("Juice", "果汁");
        put("Wine", "葡萄酒|红酒");
        put("Beer", "啤酒");
        put("Cocktail", "鸡尾酒");
        put("Soft drink", "汽水|碳酸饮料");
        put("Bottle", "瓶子|瓶装");
        put("Tableware", "餐具|碗碟");
        put("Plate", "盘子|碟子");
        put("Bowl", "碗");
        put("Cup", "杯子");
        put("Mug", "马克杯|杯子");
        put("Chopsticks", "筷子");
        put("Breakfast", "早餐|早饭");
        put("Lunch", "午餐|午饭");
        put("Dinner", "晚餐|晚饭");
        put("Buffet", "自助餐");
        put("Recipe", "食谱|菜谱");
        put("Dishware", "餐具|器皿");
        put("Baked", "烘焙");
        put("Cooking", "烹饪|做饭|下厨");
        put("Cupped hands", "捧在手心");

        // Objects, vehicles and tech
        put("Vehicle", "车辆|交通工具|车");
        put("Car", "汽车|车|小轿车");
        put("Sedan", "轿车|小汽车");
        put("Sports car", "跑车");
        put("SUV", "越野车|SUV");
        put("Van", "面包车|厢式车");
        put("Truck", "卡车|货车");
        put("Bus", "公交车|巴士");
        put("Motorcycle", "摩托车|机车");
        put("Bicycle", "自行车|单车");
        put("Bicycle wheel", "自行车轮|车轮");
        put("Tire", "轮胎");
        put("Wheel", "轮子|车轮");
        put("Airplane", "飞机|客机");
        put("Aircraft", "飞机|飞行器");
        put("Boat", "船|小船");
        put("Ship", "轮船|大船");
        put("Train", "火车|列车");
        put("Rail transport", "铁路运输|轨道交通");
        put("Building", "建筑|大楼|楼房");
        put("House", "房子|房屋|住宅");
        put("Home", "家|家里|家居");
        put("Architecture", "建筑|建筑物");
        put("Room", "房间|室内");
        put("Interior design", "室内设计|装修");
        put("Furniture", "家具");
        put("Chair", "椅子");
        put("Table", "桌子");
        put("Door", "门");
        put("Window", "窗户|窗口");
        put("Bed", "床|床铺");
        put("Sofa", "沙发");
        put("Couch", "长沙发|沙发");
        put("Lamp", "台灯|灯");
        put("Clock", "时钟|钟");
        put("Watch", "手表|腕表");
        put("Bag", "包|包包");
        put("Handbag", "手提包|女包");
        put("Backpack", "背包|双肩包");
        put("Luggage", "行李|行李箱");
        put("Umbrella", "雨伞|伞");
        put("Book", "书|书籍|书本");
        put("Paper", "纸|纸张|文件");
        put("Document", "文件|文档|证件");
        put("Receipt", "收据|小票|发票");
        put("Invoice", "发票|账单");
        put("Cheque", "支票");
        put("Money", "钱|现金|钞票");
        put("Cash", "现金|钞票");
        put("Banknote", "纸币|钞票");
        put("Coin", "硬币|金币");
        put("Credit card", "信用卡|银行卡");
        put("Screenshot", "截图|屏幕截图");
        put("Font", "字体|文字");
        put("Handwriting", "手写|笔迹|手写字");
        put("Calligraphy", "书法");
        put("Logo", "标志|商标|logo");
        put("Sign", "标志|招牌|指示牌");
        put("Signage", "招牌|标牌|标识");
        put("Poster", "海报");
        put("Billboard", "广告牌");
        put("Display device", "显示设备|显示屏");
        put("Screen", "屏幕|手机屏幕");
        put("Computer monitor", "显示器|电脑屏幕");
        put("Laptop", "笔记本电脑|电脑");
        put("Computer", "电脑|计算机");
        put("Keyboard", "键盘");
        put("Telephone", "电话|手机");
        put("Mobile phone", "手机");
        put("Smartphone", "智能手机|手机");
        put("Tablet computer", "平板电脑|平板");
        put("Television", "电视|电视机");
        put("Camera", "相机|照相机|摄像头");
        put("Lens", "镜头");
        put("Headphones", "耳机|头戴耳机");
        put("Speaker", "音箱|扬声器");
        put("Microphone", "麦克风|话筒");
        put("Jewelry", "珠宝|首饰");
        put("Ring", "戒指");
        put("Necklace", "项链");
        put("Bracelet", "手链|手镯");
        put("Earrings", "耳环|耳饰");
        put("Flowerpot", "花盆");
        put("Toy", "玩具");
        put("Doll", "玩偶|洋娃娃");
        put("Balloon", "气球");
        put("Kite", "风筝");
        put("Sports equipment", "运动器材|体育用品");
        put("Ball", "球");
        put("Football", "足球|橄榄球");
        put("Basketball", "篮球");
        put("Tennis", "网球");
        put("Swimming", "游泳");
        put("Guitar", "吉他");
        put("Musical instrument", "乐器");
        put("Piano", "钢琴");
        put("Violin", "小提琴");
        put("Drum", "鼓|架子鼓");

        // Places
        put("Restaurant", "餐厅|饭店|餐馆|饭馆");
        put("Cafe", "咖啡馆|咖啡厅");
        put("Coffeehouse", "咖啡馆|咖啡屋");
        put("Bakery", "面包店|烘焙店");
        put("Bar", "酒吧");
        put("Pub", "酒馆|酒吧");
        put("Kitchen", "厨房");
        put("Bathroom", "浴室|卫生间|洗手间");
        put("Bedroom", "卧室");
        put("Living room", "客厅|起居室");
        put("Office", "办公室|办公");
        put("Classroom", "教室");
        put("Library", "图书馆");
        put("Hospital", "医院");
        put("Store", "商店|店铺");
        put("Shop", "商店|店铺");
        put("Supermarket", "超市");
        put("Mall", "商场|购物中心");
        put("Market", "市场|集市|菜市场");
        put("Street", "街道|街景");
        put("Road", "道路|马路|公路");
        put("City", "城市|都市");
        put("Town", "城镇|小镇");
        put("Urban area", "城区|市区");
        put("Skyscraper", "摩天大楼|高楼");
        put("Bridge", "桥|桥梁");
        put("Tower", "塔|高塔");
        put("Castle", "城堡");
        put("Church", "教堂");
        put("Temple", "寺庙|庙宇");
        put("Museum", "博物馆");
        put("Stadium", "体育场|体育馆");
        put("Airport", "机场");
        put("Station", "车站");
        put("Parking lot", "停车场");
        put("Playground", "游乐场|操场");
        put("Farm", "农场|田园");
        put("Field", "田野|田地");
        put("Village", "村庄|乡村");
        put("Shopping", "购物|逛街");
        put("Celebration", "庆祝|庆典");
        put("Event", "活动|事件");
        put("Party", "派对|聚会");
        put("Festival", "节日|节庆");
        put("Stage", "舞台");
        put("Concert", "演唱会|音乐会");
        put("Game", "游戏|比赛");
        put("Sport", "运动|体育");
        put("Travel", "旅行|旅游");
        put("Vacation", "度假|假期");
        put("Leisure", "休闲|娱乐");
        put("Fun", "乐趣|开心");

        // Additional frequent labels observed in real local photo indexing.
        put("Bumper", "保险杠|车头|车身");
        put("Metal", "金属|铁|钢");
        put("Space", "空间|留白|太空");
        put("Pattern", "图案|花纹|纹路");
        put("Asphalt", "柏油路|沥青|路面");
        put("Product", "商品|产品|物品");
        put("Windshield", "挡风玻璃|车窗|前挡");
        put("Skin", "皮肤|肌肤");
        put("Jacket", "夹克|外套|上衣");
        put("Flesh", "皮肤|肤色|人体");
        put("Desk", "书桌|桌面|办公桌");
        put("Textile", "织物|布料|纺织品");
        put("Sitting", "坐姿|坐着");
        put("Eyelash", "睫毛|眼妆");
        put("Ear", "耳朵");
        put("Mouth", "嘴巴|嘴唇");
        put("Foot", "脚|足部");
        put("Aviation", "航空|飞行");
        put("Infrastructure", "基础设施|建筑设施");
        put("Roof", "屋顶|车顶");
        put("Outerwear", "外套|外衣");
        put("Standing", "站立|站着");
        put("Monochrome", "黑白|单色");
        put("Web page", "网页|网站|页面");
        put("Screenshot", "截图|屏幕截图|截屏");
        put("Saucer", "茶碟|小盘");
        put("Cutlery", "餐具|刀叉");
        put("Eating", "吃东西|进食|用餐");
        put("Race", "比赛|竞速");
        put("Toy", "玩具");
        put("Tattoo", "纹身|刺青");
        put("Sitting", "坐姿|坐着");
        put("Room", "房间|室内");
        put("Tablet computer", "平板电脑");
        put("Laptop", "笔记本电脑|电脑");
        put("Musical instrument", "乐器");
        put("Building", "建筑|大楼");
        put("House", "房子|住宅");
        put("Road", "道路|马路");
        put("Street", "街道|街景");
        put("Water", "水|水面|水景");
        put("Tree", "树|树木");
        put("Flower", "花|花朵");
        put("Plant", "植物|绿植");
        put("Room", "房间|室内");
        put("Light", "灯光|光");
        put("Lighting", "灯光|照明");
        put("Shadow", "影子|阴影");
        put("Darkness", "黑暗|夜色");
        put("Night", "夜晚|夜景|晚上");
        put("Sunlight", "阳光|日光");
        put("Sunglasses", "墨镜|太阳镜");
        put("Lipstick", "口红|唇妆");
        put("Nail", "美甲|指甲");
        put("Fashion", "时尚|穿搭");
        put("Model", "模特|模型");
    }

    private LabelDictionary() {
    }

    private static void put(String english, String chinesePipeList) {
        String key = english.toLowerCase(Locale.ROOT);
        String[] values = chinesePipeList.split("\\|");
        ZH_BY_EN.put(key, values);
        String compactKey = compact(key);
        ZH_BY_COMPACT.put(compactKey, values);
        if (values.length > 0) {
            CANONICAL_DISPLAY.put(key, values[0]);
            CANONICAL_BY_COMPACT.put(compactKey, values[0]);
        }
    }

    /** Returns Chinese synonyms for a raw English label (may be empty). */
    public static String[] chineseFor(String rawLabel) {
        if (rawLabel == null) {
            return new String[0];
        }
        String key = rawLabel.trim().toLowerCase(Locale.ROOT);
        String[] values = ZH_BY_EN.get(key);
        if (values == null) {
            values = ZH_BY_COMPACT.get(compact(key));
        }
        return values == null ? new String[0] : values;
    }

    public static String displayFor(String rawLabel) {
        String key = rawLabel.trim().toLowerCase(Locale.ROOT);
        String value = CANONICAL_DISPLAY.get(key);
        if (value == null) {
            value = CANONICAL_BY_COMPACT.get(compact(key));
        }
        if (value == null) {
            String[] values = chineseFor(key);
            if (values.length > 0) {
                value = values[0];
            }
        }
        return value == null ? rawLabel : value;
    }

    /**
     * Builds both searchable columns and a human-readable tag line from ML Kit labels.
     */
    public static LabelResult describe(List<String> rawLabels) {
        Set<String> enNorm = new LinkedHashSet<>();
        Set<String> zhNorm = new LinkedHashSet<>();
        Set<String> display = new LinkedHashSet<>();
        for (String raw : rawLabels) {
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            String lower = raw.trim().toLowerCase(Locale.ROOT);
            enNorm.add(compact(lower));
            String[] zh = chineseFor(lower);
            if (zh.length > 0) {
                for (String z : zh) {
                    zhNorm.add(compact(z));
                }
                if (display.size() < 4) {
                    display.add(displayFor(lower));
                }
            } else {
                // Keep a readable English fallback only when no Chinese translation exists.
                if (display.size() < 4) {
                    display.add(raw.trim());
                }
            }
        }
        return new LabelResult(joinPipe(enNorm), joinPipe(zhNorm), joinComma(display));
    }

    /**
     * Rebuilds Chinese search terms/display for rows indexed by an older dictionary version.
     * Stored labels_en contains compact lowercase tokens: |screenshot|paper|...
     */
    public static LabelResult fromStoredEnglish(String storedLabelsEn) {
        Set<String> enNorm = new LinkedHashSet<>();
        Set<String> zhNorm = new LinkedHashSet<>();
        Set<String> display = new LinkedHashSet<>();
        if (storedLabelsEn != null) {
            for (String token : storedLabelsEn.split("\\|")) {
                String compactToken = compact(token);
                if (compactToken.isEmpty()) {
                    continue;
                }
                enNorm.add(compactToken);
                String[] zh = ZH_BY_COMPACT.get(compactToken);
                if (zh != null && zh.length > 0) {
                    for (String z : zh) {
                        zhNorm.add(compact(z));
                    }
                    if (display.size() < 4) {
                        display.add(zh[0]);
                    }
                } else if (display.size() < 4) {
                    display.add(compactToken);
                }
            }
        }
        return new LabelResult(joinPipe(enNorm), joinPipe(zhNorm), joinComma(display));
    }

    private static String joinPipe(Set<String> values) {
        if (values.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("|");
        for (String v : values) {
            sb.append(v).append('|');
        }
        return sb.toString();
    }

    private static String joinComma(Set<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(v);
        }
        return sb.toString();
    }

    public static String compact(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
                .replace("\u00A0", "")
                .replace("\u200B", "")
                .replaceAll("\\s+", "")
                .trim();
    }

    /** Extra folder synonyms so "微信"/"截图" can be used as filters even when OCR is empty. */
    public static String folderAliases(String bucket, String relPath) {
        String raw = ((bucket == null ? "" : bucket) + " " + (relPath == null ? "" : relPath)).toLowerCase(Locale.ROOT);
        List<String> aliases = new ArrayList<>();
        if (raw.contains("weixin") || raw.contains("wechat")) {
            aliases.add("微信 weixin wechat");
        }
        if (raw.contains("weixinwork") || raw.contains("wecom") || raw.contains("wxwork")) {
            aliases.add("企业微信 工作微信 wecom");
        }
        if (raw.contains("screenshot") || raw.contains("截屏")) {
            aliases.add("截图 截屏 screenshot");
        }
        if (raw.contains("camera") || raw.contains("dcim/camera")) {
            aliases.add("相机 拍照 camera");
        }
        if (raw.contains("lark") || raw.contains("feishu")) {
            aliases.add("飞书 lark");
        }
        if (raw.contains("douyin") || raw.contains("aweme")) {
            aliases.add("抖音 douyin");
        }
        if (raw.contains("alipay")) {
            aliases.add("支付宝 alipay");
        }
        if (raw.contains("weibo")) {
            aliases.add("微博 weibo");
        }
        if (raw.contains("save_image") || raw.contains("download")
                || (bucket != null && "pictures".equalsIgnoreCase(bucket.trim()))) {
            aliases.add("保存图片 下载 saved");
        }
        if (aliases.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String a : aliases) {
            sb.append(a).append(' ');
        }
        return sb.toString();
    }

    public static final class LabelResult {
        public final String labelsEnNorm;
        public final String labelsZhNorm;
        public final String labelsDisplay;

        public LabelResult(String labelsEnNorm, String labelsZhNorm, String labelsDisplay) {
            this.labelsEnNorm = labelsEnNorm;
            this.labelsZhNorm = labelsZhNorm;
            this.labelsDisplay = labelsDisplay;
        }
    }
}
