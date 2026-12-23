package io.github.localledger.classify;

import java.util.Locale;

/** 内置商户关键词映射；只做确定性分类，不联网、不学习。 */
public final class MerchantCategoryMapper {
    private static final String[][] RULES = {
            {"餐饮", "餐", "饭", "食", "面", "粉", "茶", "咖啡", "奶茶", "火锅", "烧烤",
                    "麦当劳", "肯德基", "星巴克", "瑞幸", "蜜雪", "美团", "饿了么"},
            {"交通", "地铁", "公交", "滴滴", "打车", "出租", "加油", "停车", "高速",
                    "铁路", "12306", "航空", "机票", "高德", "哈啰"},
            {"购物", "超市", "便利店", "商场", "淘宝", "天猫", "京东", "拼多多", "盒马",
                    "沃尔玛", "屈臣氏", "优衣库", "名创优品"},
            {"居住", "物业", "房租", "租金", "水费", "电费", "燃气", "宽带", "话费",
                    "中国移动", "中国联通", "中国电信"},
            {"医疗", "医院", "药房", "药店", "诊所", "体检", "医保", "挂号"},
            {"教育", "学校", "培训", "教育", "书店", "学费", "幼儿园", "大学"},
            {"娱乐", "电影", "影院", "ktv", "游戏", "视频", "音乐", "健身", "游泳",
                    "演出", "门票"},
            {"人情", "红包", "礼金", "婚礼", "份子", "随礼"}
    };

    private MerchantCategoryMapper() {
    }

    /** 命中返回分类名，未命中返回 null；空商户不猜。 */
    public static String map(String merchant) {
        if (merchant == null) return null;
        String text = merchant.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return null;
        for (String[] rule : RULES) {
            for (int i = 1; i < rule.length; i++) {
                if (text.contains(rule[i])) return rule[0];
            }
        }
        return null;
    }
}
