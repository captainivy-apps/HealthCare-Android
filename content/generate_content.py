#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generates content/content.json, the offline authoritative content pack.

Every rule/food/interaction carries a source label that points at one of the
entries in meta.sources. Content is reviewed by a pharmacist / clinician /
dietitian before release (see README). Run:
    python3 content/generate_content.py
and copy content.json into app/src/main/assets/content.json.
"""
import json
import os

from extra_data import foods_extra, drugs, interactions_extra, followups_extra

S_DIET = "《中国居民膳食指南（2022）》，中国营养学会"
S_HYPER = "《成人高血压食养指南（2023年版）》，国家卫生健康委"
S_DM = "《成人糖尿病食养指南（2023年版）》，国家卫生健康委"
S_LIPID = "《成人高脂血症食养指南（2023年版）》，国家卫生健康委"
S_GOUT = "《成人痛风及高尿酸血症食养指南（2024年版）》，国家卫生健康委"
S_CKD = "《成人慢性肾脏病食养指南（2024年版）》，国家卫生健康委"
S_OBESITY = "《成人肥胖食养指南（2024年版）》，国家卫生健康委"
S_BONE = "《原发性骨质疏松症诊疗指南（2022）》，中华医学会骨质疏松和骨矿盐疾病分会"
S_FOOD = "《中国食物成分表（标准版第6版）》，北京大学医学出版社"
S_LABEL = "国家药监局核准的药品说明书（通用名整理）"
S_PHARM = "《临床用药须知》，国家药典委员会"

source_names = [
    ("diet2022", S_DIET),
    ("hypertension2023", S_HYPER),
    ("diabetes2023", S_DM),
    ("lipid2023", S_LIPID),
    ("gout2024", S_GOUT),
    ("ckd2024", S_CKD),
    ("obesity2024", S_OBESITY),
    ("bone2022", S_BONE),
    ("food_table", S_FOOD),
    ("drug_label", S_LABEL),
    ("pharmacopoeia_clinical", S_PHARM),
]

conditions = [
    {
        "code": "hypertension", "name": "高血压", "summary": "减盐是第一要务，多吃蔬菜水果和全谷物，限酒，控制体重。",
        "rules": [
            ("AVOID", "每日食盐不超过 5 克", "用限盐勺；少用酱油、蚝油、豆瓣酱、腌制品；警惕挂面和加工食品中的隐形盐。", S_HYPER),
            ("AVOID", "慎用低钠高钾盐", "正在服用 ACEI/ARB 类降压药、保钾利尿剂或肾功能不全者，使用低钠盐（含钾）前请咨询医生。", S_HYPER),
            ("RECOMMEND", "餐餐有蔬菜，天天有水果", "每天蔬菜约 300~500 克，其中深色蔬菜占一半；水果 200~350 克，不喝果汁代替。", S_DIET),
            ("RECOMMEND", "主食粗细搭配", "每天全谷物和杂豆 50~150 克，薯类 50~100 克，占主食的三分之一左右。", S_DIET),
            ("RECOMMEND", "选低脂奶和优质蛋白", "每天奶及奶制品 300~500 克，鱼禽蛋瘦肉适量，少吃肥肉和加工肉。", S_HYPER),
            ("LIMIT", "限制饮酒", "建议不饮酒；如饮酒，男性每日酒精不超过 25 克，女性不超过 15 克。", S_DIET),
            ("LIMIT", "控制体重和腰围", "超重肥胖者减重有助于降压；男性腰围 <90 cm，女性 <85 cm。", S_HYPER),
        ],
    },
    {
        "code": "diabetes_t2", "name": "2 型糖尿病", "summary": "主食定量、粗细搭配、规律进餐，优先低血糖生成指数（GI）食物。",
        "rules": [
            ("RECOMMEND", "主食定量，粗细搭配", "每餐主食约一个拳头大小，全谷物占三分之一以上；具体总量请按医生或营养师方案。", S_DM),
            ("RECOMMEND", "优先选择低 GI 食物", "如燕麦、糙米、荞麦、杂豆、苹果、梨、酸奶等，少选白粥、糯米饭和精制甜点。", S_DM),
            ("RECOMMEND", "餐餐有蔬菜，深色过半", "每天蔬菜 300~500 克，绿叶菜、菌菇、瓜茄类换着吃。", S_DM),
            ("LIMIT", "水果适量，选低糖", "血糖控制平稳时，可在两餐之间吃 100~200 克低糖水果，不建议喝果汁。", S_DM),
            ("LIMIT", "少油少盐，限制含糖饮料", "不吃添加糖和含糖饮料；烹调油每天 25~30 克，食盐不超过 5 克。", S_DM),
            ("LIMIT", "规律进餐，避免低血糖", "定时定量，不随意漏餐；使用降糖药或胰岛素者随身携带糖果。", S_DM),
        ],
    },
    {
        "code": "hyperlipidemia", "name": "高脂血症", "summary": "控制总能量和饱和脂肪，增加蔬菜、全谷物、鱼类和豆制品。",
        "rules": [
            ("AVOID", "减少饱和脂肪和反式脂肪", "少吃肥肉、动物油、黄油、油炸食品、糕点和奶茶。", S_LIPID),
            ("AVOID", "限制高胆固醇食物", "动物内脏、蛋黄不过量；高胆固醇血症者尤其注意。", S_LIPID),
            ("RECOMMEND", "多吃蔬菜、水果和全谷物", "每天蔬菜 300~500 克，全谷物和杂豆 50~150 克，增加膳食纤维。", S_LIPID),
            ("RECOMMEND", "经常吃鱼和豆制品", "每周吃鱼 2 次左右，适量豆制品替代部分红肉。", S_LIPID),
            ("RECOMMEND", "用植物油代替动物油", "烹调油每天 20~25 克，选橄榄油、菜籽油等，少煎炸多蒸煮。", S_DIET),
            ("LIMIT", "限制饮酒和高糖食物", "戒酒；少喝含糖饮料，少吃甜食，控制精制碳水。", S_LIPID),
        ],
    },
    {
        "code": "gout", "name": "高尿酸血症 / 痛风", "summary": "限制高嘌呤食物和酒精，多喝水，控制体重，优选低嘌呤食物。",
        "rules": [
            ("AVOID", "避免高嘌呤食物", "动物内脏、浓肉汤、部分海鲜（沙丁鱼、凤尾鱼、贝类）应严格限制。", S_GOUT),
            ("AVOID", "限制酒精，尤其是啤酒", "痛风急性发作期应戒酒；白酒、黄酒、啤酒均升高尿酸。", S_GOUT),
            ("AVOID", "少喝含果糖饮料", "含糖饮料和果汁会升高尿酸，用白开水或淡茶代替。", S_GOUT),
            ("RECOMMEND", "每天足量饮水", "心肾功能正常者建议每天饮水 2000~3000 毫升，以白开水、淡茶为主。", S_GOUT),
            ("RECOMMEND", "多吃低嘌呤的蔬菜和低脂奶", "新鲜蔬菜、低脂奶和鸡蛋是较好的选择；豆制品适量。", S_GOUT),
            ("LIMIT", "控制体重，避免快速减重", "平稳减重，避免饥饿或生酮饮食诱发痛风发作。", S_GOUT),
        ],
    },
    {
        "code": "ckd", "name": "慢性肾脏病", "summary": "低盐、优质低蛋白，控磷控钾需按肾功能分期遵医嘱执行。",
        "rules": [
            ("AVOID", "低盐饮食", "食盐每天不超过 5 克，少吃咸菜、腌肉和各种加工食品。", S_CKD),
            ("LIMIT", "蛋白质总量需遵医嘱", "未透析者通常需限制总蛋白并优选优质蛋白；具体摄入量请按肾功能分期由医生或营养师制定。", S_CKD),
            ("LIMIT", "限制高钾食物（按血钾情况）", "血钾高时减少香蕉、橙子、土豆、菠菜、菌菇等高钾食物，蔬菜可先焯水；血钾正常者不要盲目限钾。", S_CKD),
            ("LIMIT", "限制高磷食物", "少吃动物内脏、加工肉类、含磷添加剂的饮料和加工食品，具体遵医嘱。", S_CKD),
            ("LIMIT", "慎用低钠盐和无盐酱油", "这类产品常含钾，慢性肾脏病和高钾风险者使用前必须咨询医生。", S_CKD),
            ("RECOMMEND", "保证充足能量", "在限制蛋白的同时保证足够主食和油脂摄入，避免营养不良。", S_CKD),
        ],
    },
    {
        "code": "chd", "name": "冠心病", "summary": "清淡低盐低脂饮食，多吃蔬果全谷物，优选鱼类，戒烟限酒。",
        "rules": [
            ("AVOID", "低盐低脂", "食盐不超过 5 克；少吃肥肉、动物内脏、油炸食品。", S_LIPID),
            ("RECOMMEND", "多吃蔬菜、水果和全谷物", "每天蔬菜 300~500 克，水果 200~350 克，主食粗细搭配。", S_DIET),
            ("RECOMMEND", "每周吃鱼，适量豆制品", "选择清蒸、炖煮，少油煎炸。", S_DIET),
            ("RECOMMEND", "规律进餐，避免过饱", "少量多餐，晚餐不过饱，避免暴饮暴食。", S_HYPER),
            ("LIMIT", "戒烟限酒", "戒烟，避免二手烟；不饮酒最好。", S_DIET),
            ("LIMIT", "控制体重，保持活动", "在医生允许下进行中等强度运动，如快走、太极。", S_LIPID),
        ],
    },
    {
        "code": "osteoporosis", "name": "骨质疏松", "summary": "足量钙和维生素 D，适度蛋白，少盐，戒烟限酒。",
        "rules": [
            ("RECOMMEND", "每天足量奶制品", "每天奶及奶制品 300~500 克，可选低脂奶或无糖酸奶。", S_BONE),
            ("RECOMMEND", "多吃富钙食物", "豆腐、深绿色蔬菜、芝麻、小鱼小虾等；必要时在医生指导下补充钙剂和维生素 D。", S_BONE),
            ("RECOMMEND", "充足优质蛋白", "鱼、禽、蛋、瘦肉、豆制品适量，避免蛋白质摄入过低。", S_BONE),
            ("LIMIT", "少盐、少咖啡因、戒烟限酒", "高盐会增加钙流失；咖啡每天适量，戒烟限酒。", S_BONE),
            ("LIMIT", "避免跌倒相关风险", "保证日照和适度负重运动；行动不便者注意居家防滑。", S_BONE),
            ("LIMIT", "钙剂与部分药物错开", "钙剂不要与左甲状腺素、铁剂、双膦酸盐同服，间隔时间请咨询药师。", S_LABEL),
        ],
    },
    {
        "code": "obesity", "name": "肥胖", "summary": "控制总能量，三餐合理分配，多蔬果全谷物，少高糖高油食物，配合运动。",
        "rules": [
            ("LIMIT", "控制总能量摄入", "在医生或营养师指导下确定每日能量目标，不采用极端节食。", S_OBESITY),
            ("RECOMMEND", "调整餐盘结构", "半盘蔬菜、四分之一优质蛋白、四分之一全谷物主食。", S_OBESITY),
            ("AVOID", "少吃高糖高油食物", "含糖饮料、甜点、油炸食品、肥肉和加工肉尽量少吃。", S_OBESITY),
            ("RECOMMEND", "进餐顺序与速度", "先吃蔬菜，再吃蛋白，最后吃主食；细嚼慢咽，每餐约 20 分钟。", S_OBESITY),
            ("LIMIT", "规律三餐，不吃夜宵", "定时定量，晚餐不过晚、不过饱。", S_OBESITY),
            ("RECOMMEND", "每周规律运动", "在医生允许下每周至少 150 分钟中等强度有氧运动，配合抗阻运动。", S_OBESITY),
        ],
    },
]

# tag vocabulary:
# LOW_GI HIGH_GI HIGH_K HIGH_PURINE HIGH_NA HIGH_CA HIGH_FAT HIGH_FIBER HIGH_VITK HIGH_PHOS HIGH_OXALATE
foods_raw = [
    # (name, pinyin, initials, category, kcal, nutrients, tags, serving, preparation, benefit, caution)
    ("粳米（大米）", "jingmi", "jm", "谷薯", 346, "碳水化合物 77.9g，蛋白质 7.4g", ["HIGH_GI"], "每餐生重约 50~75g（一拳半熟饭）", "煮饭、熬粥；升糖较快，糖友宜与杂粮搭配", "提供能量的基础主食", "血糖偏高者不宜单独大量吃白粥"),
    ("糙米", "caomi", "cm", "谷薯", 348, "碳水化合物 75g，膳食纤维 3.4g", ["LOW_GI", "HIGH_FIBER"], "占主食的三分之一至一半", "提前浸泡后与白米同煮", "保留胚层，膳食纤维较丰富", "胃肠功能弱者可少量尝试"),
    ("燕麦片（全谷物）", "yanmaipian", "ymp", "谷薯", 377, "碳水化合物 66.9g，膳食纤维 10.6g，蛋白质 15g", ["LOW_GI", "HIGH_FIBER"], "每餐干重 30~50g", "用水或牛奶煮成燕麦粥，选无添加糖的纯燕麦", "富含可溶性膳食纤维，饱腹感强", "选配料表只有燕麦的产品"),
    ("小米", "xiaomi", "xm", "谷薯", 361, "碳水化合物 75.1g，蛋白质 9g", ["HIGH_FIBER"], "每餐 50~75g，可与大米同煮", "煮粥、蒸饭", "易消化，含 B 族维生素", "小米粥升糖较快，糖友注意总量"),
    ("荞麦面", "qiaomaimian", "qmm", "谷薯", 340, "碳水化合物 70g，蛋白质 12g", ["LOW_GI", "HIGH_FIBER"], "每餐干重 60~80g", "煮面搭配蔬菜和蛋白", "低 GI 主食选择之一", "选荞麦粉含量高的产品"),
    ("玉米（鲜）", "yumi", "ym", "谷薯", 112, "碳水化合物 22.8g，膳食纤维 2.9g", ["HIGH_FIBER"], "每次半根至一根", "蒸煮，代替部分主食", "全谷物杂粮，含膳食纤维", "玉米须水不能代替降糖药"),
    ("红薯", "hongshu", "hs", "谷薯", 86, "碳水化合物 24.7g，膳食纤维 1.6g", ["HIGH_FIBER", "HIGH_K"], "每次约 100g，相应减少主食", "蒸、煮，少油炸", "富含膳食纤维和钾", "胃酸多者不宜空腹大量吃"),
    ("土豆", "tudou", "td", "谷薯", 77, "碳水化合物 17.2g，钾 342mg", ["HIGH_K", "HIGH_GI"], "每次约 100g，替代部分主食", "蒸煮炖，少炸薯条", "含钾较丰富，可作主食", "糖友注意控制量；高钾风险者遵医嘱"),
    ("山药", "shanyao", "sy", "谷薯", 57, "碳水化合物 12.4g，钾 213mg", ["HIGH_K"], "每次 100~150g", "蒸食或炖汤", "口感软糯，适合老人", "作为薯类，需计入主食"),
    ("白馒头", "mantou", "mt", "谷薯", 223, "碳水化合物 47g，蛋白质 7g", ["HIGH_GI"], "每次半个至一个", "搭配蔬菜和蛋白一起吃", "方便的主食", "升糖较快，糖友控制量"),
    ("全麦面包", "quanmaimianbao", "qmmb", "谷薯", 246, "碳水化合物 45g，膳食纤维 6g", ["HIGH_FIBER", "LOW_GI"], "每次 1~2 片", "选配料首位为全麦粉、少添加糖的产品", "便于早餐搭配", "注意有些产品只是添加焦糖色"),
    ("粉丝（干）", "fensi", "fs", "谷薯", 338, "碳水化合物 83.7g", ["HIGH_GI"], "少量，计入主食", "炖煮", "主食替代之一", "升糖快，不宜大量"),
    ("菠菜", "bocai", "bc", "蔬菜", 28, "钾 311mg，叶酸 194μg，维生素 K 含量较高", ["HIGH_K", "HIGH_FIBER", "HIGH_VITK", "HIGH_OXALATE"], "每次 100~150g", "沸水焯 1 分钟再炒，可减少部分草酸和钾", "深色绿叶菜，富含叶酸和维生素 K", "服华法林者保持摄入稳定；肾结石者焯水"),
    ("油菜", "youcai", "yc", "蔬菜", 25, "钙 108mg，钾 210mg，维生素 K 丰富", ["HIGH_CA", "HIGH_K", "HIGH_VITK", "HIGH_FIBER"], "每次 100~200g", "清炒、焯拌", "含钙较高的绿叶菜", "服华法林者保持摄入量稳定"),
    ("上海青", "shanghaiqing", "shq", "蔬菜", 18, "钙 56mg，钾 178mg", ["HIGH_CA", "HIGH_K", "HIGH_VITK"], "每次 100~200g", "清炒、煮汤", "清淡易做的绿叶菜", "服华法林者保持稳定"),
    ("油麦菜", "youmaicai", "ymc", "蔬菜", 15, "钾 164mg，维生素 K 丰富", ["HIGH_K", "HIGH_VITK"], "每次 100~200g", "蒜蓉清炒或白灼", "爽口绿叶菜", "服华法林者保持稳定"),
    ("西兰花", "xilanhua", "xlh", "蔬菜", 36, "钾约 300mg，维生素 C 约 50mg", ["HIGH_K", "HIGH_FIBER", "HIGH_VITK"], "每次 100~200g", "焯水后清炒或凉拌", "十字花科蔬菜，含多种维生素", "服华法林者保持稳定；甲状腺问题者煮熟吃"),
    ("芹菜", "qincai", "qc", "蔬菜", 14, "钾 206mg，膳食纤维 1.2g", ["HIGH_K", "HIGH_FIBER"], "每次 100~200g", "清炒、凉拌芹菜叶也可食", "高纤维、高钾蔬菜", "芹菜汁不能代替降压药"),
    ("西红柿", "xihongshi", "xhs", "蔬菜", 15, "钾 163mg，番茄红素丰富", ["HIGH_K"], "每天 1~2 个", "生吃或熟吃均可，熟吃利于番茄红素吸收", "低能量蔬菜，可当水果或蔬菜", "胃酸多者不空腹大量生吃"),
    ("黄瓜", "huanggua", "hg", "蔬菜", 16, "钾 102mg，水分 96%", [], "每次 100~200g", "生吃、凉拌、炒食", "清爽低能量", "腌黄瓜含盐高，少选"),
    ("大白菜", "dabaicai", "dbc", "蔬菜", 20, "钾 130mg，维生素 C 31mg", ["HIGH_FIBER"], "每次 100~200g", "炖、炒、煮汤", "含水量高、易消化", "无特殊禁忌"),
    ("冬瓜", "donggua", "dg", "蔬菜", 12, "钾 78mg，水分高", [], "每次 150~200g", "炖汤、清炒", "能量很低，适合控体重", "冬瓜汤不要熬得太咸"),
    ("苦瓜", "kugua", "kg", "蔬菜", 22, "钾 256mg，维生素 C 56mg", ["HIGH_K"], "每次 100~150g", "焯水后清炒或凉拌", "低能量蔬菜", "苦瓜不能替代降糖药"),
    ("茄子", "qiezi", "qz", "蔬菜", 23, "钾 142mg，膳食纤维 1.3g", ["HIGH_K", "HIGH_FIBER"], "每次 100~150g", "蒸茄子、少油炖，避免油炸吸油", "低能量蔬菜", "红烧茄子通常油盐较多"),
    ("青椒", "qingjiao", "qj", "蔬菜", 22, "维生素 C 72mg，钾 142mg", [], "每次 50~100g", "清炒配菜", "富含维生素 C", "胃肠敏感者少量"),
    ("胡萝卜", "huluobo", "hlb", "蔬菜", 41, "β-胡萝卜素丰富，膳食纤维 1.1g", ["HIGH_FIBER"], "每次 100g", "熟吃或与少量油同炒利于吸收", "富含胡萝卜素", "无特殊禁忌"),
    ("鲜香菇", "xianggu", "xg", "蔬菜", 26, "钾约 300mg（鲜），膳食纤维丰富", ["HIGH_K", "HIGH_FIBER"], "每次 50~100g", "炖煮、清炒，彻底煮熟", "菌菇类，含多糖和膳食纤维", "高钾风险者遵医嘱；痛风急性期适量"),
    ("绿豆芽", "lvdouya", "ldy", "蔬菜", 18, "钾 68mg，维生素 C 6mg", ["HIGH_FIBER"], "每次 100~200g", "清炒、焯拌", "低能量蔬菜", "无特殊禁忌"),
    ("木耳（干）", "muer", "me", "蔬菜", 265, "膳食纤维 29.9g，钾 757mg", ["HIGH_K", "HIGH_FIBER"], "干重每次 5~10g（泡发后一盘）", "充分泡发后煮熟，泡发不宜超过数小时", "富含膳食纤维", "高钾风险者遵医嘱；不吃长时间泡发的木耳"),
    ("海带（鲜）", "haidai", "hd", "蔬菜", 13, "碘丰富，钾 246mg", ["HIGH_K"], "每次 50~100g", "炖汤、凉拌", "含碘丰富的海藻类", "甲亢患者遵医嘱；高钾风险者注意"),
    ("苹果", "pingguo", "pg", "水果", 53, "碳水化合物 13.7g，膳食纤维 1.7g，钾 119mg", ["LOW_GI", "HIGH_FIBER"], "每天 1 个中等大小（约 200g）", "洗净带皮吃", "低 GI 水果，含果胶", "糖友在两餐之间吃，控制量"),
    ("梨", "li", "l", "水果", 50, "碳水化合物 13.3g，钾 92mg", ["LOW_GI"], "每天 1 个中等大小", "生吃或蒸梨", "含水量高，低 GI 水果", "腹泻者少量"),
    ("香蕉", "xiangjiao", "xj", "水果", 93, "钾 256mg，碳水化合物 22g", ["HIGH_K"], "每次半根至一根", "直接食用", "富含钾，适合血压高且血钾正常者", "肾功能不全、服保钾药者遵医嘱"),
    ("橙子", "chengzi", "cz", "水果", 48, "维生素 C 33mg，钾 159mg", ["LOW_GI", "HIGH_K"], "每天 1 个", "直接吃果肉，不喝果汁", "低 GI 水果，富含维生素 C", "高钾风险者遵医嘱"),
    ("柚子", "youzi", "yz", "水果", 42, "维生素 C 23mg，钾 119mg", ["LOW_GI"], "每天 1~2 瓣（约 100g）", "直接食用", "低 GI 水果", "服用他汀类、部分降压药（硝苯地平/氨氯地平）期间避免大量吃柚子或西柚"),
    ("西瓜", "xigua", "xg", "水果", 31, "碳水化合物 7.9g，钾 112mg", ["HIGH_GI", "HIGH_K"], "每次 1~2 块（约 200g）", "直接食用，不吃冰镇过多", "含水量高，夏季解暑", "升糖较快，糖友少量"),
    ("草莓", "caomei", "cm", "水果", 32, "维生素 C 47mg，钾 131mg", ["LOW_GI"], "每次 100~150g（约 6~8 颗）", "洗净直接吃", "低能量低 GI 水果", "注意清洗干净"),
    ("蓝莓", "lanmei", "lm", "水果", 57, "膳食纤维 2.4g，钾 77mg", ["LOW_GI", "HIGH_FIBER"], "每次 50~100g", "洗净直接吃", "含花青素和膳食纤维", "价格较高可换其他浆果"),
    ("猕猴桃", "mihoutao", "mht", "水果", 61, "维生素 C 62mg，钾 144mg", ["LOW_GI", "HIGH_K"], "每天 1~2 个", "去皮直接吃", "维生素 C 丰富", "胃酸多者不空腹吃"),
    ("樱桃", "yingtao", "yt", "水果", 46, "钾 232mg，碳水化合物 10.2g", ["LOW_GI", "HIGH_K"], "每次约 100g（10~15 颗）", "洗净直接吃", "低 GI 水果", "高钾风险者遵医嘱"),
    ("荔枝", "lizhi", "lz", "水果", 71, "碳水化合物 16.6g，钾 151mg", ["HIGH_GI"], "每次 3~5 颗", "直接食用，不空腹大量吃", "含糖较高，尝鲜即可", "糖友慎食；老人不宜空腹吃"),
    ("龙眼", "longyan", "ly", "水果", 71, "碳水化合物 16.6g，钾 248mg", ["HIGH_GI", "HIGH_K"], "每次 3~5 颗", "直接食用", "含糖较高", "糖友慎食"),
    ("鲜枣", "xianzao", "xz", "水果", 122, "维生素 C 243mg，钾 375mg", ["HIGH_K"], "每次 3~5 颗", "洗净直接吃", "维生素 C 含量很高", "糖分较高，糖友少量"),
    ("火龙果", "huolongguo", "hlg", "水果", 55, "膳食纤维 1.9g，钾 20mg", ["LOW_GI", "HIGH_FIBER"], "每次半个（约 150g）", "切开用勺挖食", "膳食纤维较丰富", "红心火龙果含糖稍高，注意量"),
    ("鸡胸肉", "jixiongrou", "jxr", "肉蛋奶", 133, "蛋白质 19.4g，脂肪 5g", [], "每餐 50~75g（约手掌心大小）", "水煮、清蒸、炒，少油炸", "低脂优质蛋白", "痛风急性期适量"),
    ("鸡蛋", "jidan", "jd", "肉蛋奶", 144, "蛋白质 13.3g，脂肪 8.8g", [], "每天 1 个，遵医嘱可调整", "水煮蛋、蒸蛋羹，少油煎", "优质蛋白和多种营养素", "高胆固醇者按医生建议控制蛋黄"),
    ("猪瘦肉", "zhushourou", "zsr", "肉蛋奶", 143, "蛋白质 20.3g，脂肪 6.2g", [], "每餐 50~75g", "炖煮炒，少选肥肉", "优质蛋白和铁", "高血脂者控制量，选瘦肉"),
    ("牛肉（瘦）", "niurou", "nr", "肉蛋奶", 106, "蛋白质 20.2g，脂肪 2.3g", ["HIGH_PURINE"], "每餐 50~75g", "炖煮，少喝浓肉汤", "优质蛋白和铁", "痛风急性期避免，缓解期少量"),
    ("羊肉（瘦）", "yangrou", "yr", "肉蛋奶", 118, "蛋白质 20.5g，脂肪 3.9g", ["HIGH_PURINE"], "每餐 50~75g", "炖煮，少喝浓汤", "优质蛋白", "痛风急性期避免"),
    ("三文鱼", "sanwenyu", "swy", "肉蛋奶", 139, "蛋白质 17.2g，脂肪 7.8g", [], "每周 1~2 次，每次 50~75g", "清蒸或少油煎", "富含优质蛋白和 ω-3 脂肪酸", "痛风缓解期适量"),
    ("带鱼", "daiyu", "dy", "肉蛋奶", 127, "蛋白质 17.7g，脂肪 4.9g", ["HIGH_PURINE"], "每周 1 次，每次 50~75g", "清蒸、少油煎", "鱼类蛋白", "痛风患者限制"),
    ("沙丁鱼", "shadingyu", "sdy", "肉蛋奶", 89, "蛋白质 19.8g，钙丰富", ["HIGH_PURINE"], "痛风患者避免", "清蒸或煮", "高嘌呤鱼类", "高尿酸和痛风患者避免"),
    ("虾", "xia", "x", "肉蛋奶", 93, "蛋白质 18.6g，钙 62mg", ["HIGH_PURINE"], "每次 50~75g", "白灼、清蒸", "低脂高蛋白", "痛风急性期避免"),
    ("蟹", "xie", "x", "肉蛋奶", 95, "蛋白质 17.5g", ["HIGH_PURINE"], "每次少量", "清蒸", "高蛋白水产", "痛风急性期避免；过敏者不吃"),
    ("猪肝", "zhugan", "zg", "肉蛋奶", 129, "铁 22.6mg，维生素 A 丰富，胆固醇高", ["HIGH_PURINE", "HIGH_NA", "HIGH_PHOS"], "高血脂、痛风者避免", "不宜大量常吃", "富含铁和维生素 A", "高尿酸、高血脂、高磷风险者避免"),
    ("五花肉", "wuhuarou", "whr", "肉蛋奶", 395, "脂肪 37g，蛋白质 13g", ["HIGH_FAT"], "尽量少吃", "少选红烧、油炸", "高能量高脂肪", "高血脂、肥胖、冠心病者少吃"),
    ("腊肉", "larou", "lr", "肉蛋奶", 498, "脂肪 48g，钠含量高", ["HIGH_NA", "HIGH_FAT"], "尽量少吃", "腌制熏制食品", "高盐高脂", "高血压、肾病、心血管病者少吃"),
    ("火腿肠", "huotuichang", "htc", "肉蛋奶", 212, "钠 771mg 以上，含磷添加剂", ["HIGH_NA", "HIGH_FAT", "HIGH_PHOS"], "尽量少吃", "加工肉制品", "方便但高盐", "高血压、肾病者少吃"),
    ("咸鱼", "xianyu", "xy", "肉蛋奶", 170, "钠含量很高", ["HIGH_NA", "HIGH_PURINE"], "尽量不吃", "腌制食品", "高盐", "高血压、肾病、痛风者不吃"),
    ("牛奶（全脂）", "niunai", "nn", "肉蛋奶", 54, "钙 104mg，蛋白质 3g", ["HIGH_CA"], "每天 300~500ml（1~2 盒）", "直接饮用或加热，乳糖不耐受可选无乳糖奶", "钙的良好来源", "左甲状腺素需与牛奶间隔；服双膦酸盐后不宜立即喝牛奶"),
    ("低脂牛奶", "difiniunai", "dfnn", "肉蛋奶", 42, "钙 104mg，脂肪 1.3g", ["HIGH_CA"], "每天 300~500ml", "直接饮用", "减脂同时补钙", "同上"),
    ("无糖酸奶", "wutangsuannai", "wtsn", "肉蛋奶", 72, "钙 118mg，蛋白质 2.5g", ["HIGH_CA", "LOW_GI"], "每天 100~200g", "冷藏直接吃，选配料无添加糖", "发酵乳制品，含益生菌", "注意储存温度"),
    ("奶酪", "nailao", "nl", "肉蛋奶", 328, "钙 799mg，钠 581mg，脂肪 23.5g", ["HIGH_CA", "HIGH_NA", "HIGH_FAT"], "每次 10~20g 少量", "配合蔬菜或全麦面包", "浓缩补钙", "高盐高脂，高血压、肥胖者少量"),
    ("豆浆（无糖）", "doujiang", "dj", "肉蛋奶", 31, "蛋白质 3g，钾 117mg", ["LOW_GI", "HIGH_K"], "每天 200~300ml", "自制或买无糖豆浆，煮沸后喝", "大豆蛋白饮品", "左甲状腺素、铁剂宜与豆浆间隔；痛风缓解期适量"),
    ("北豆腐", "beidoufu", "bdf", "肉蛋奶", 116, "钙 105mg，蛋白质 12.2g", ["HIGH_CA", "HIGH_PHOS"], "每餐 50~100g", "炖、煮、蒸，少油煎", "植物蛋白和钙", "痛风缓解期适量；高磷风险者遵医嘱"),
    ("南豆腐", "nandoufu", "ndf", "肉蛋奶", 87, "钙 44mg，蛋白质 6.2g", ["HIGH_CA"], "每餐 50~100g", "豆腐汤、蒸豆腐", "口感嫩，适合老人", "痛风缓解期适量"),
    ("黄豆", "huangdou", "hd", "肉蛋奶", 390, "蛋白质 35g，钾 1503mg，磷 465mg", ["HIGH_PURINE", "HIGH_K", "HIGH_FIBER", "HIGH_PHOS"], "每次干重 15~25g", "打豆浆或煮食，充分煮熟", "优质植物蛋白", "痛风急性期、高钾高磷风险者遵医嘱"),
    ("黑豆", "heidou", "hd", "肉蛋奶", 401, "蛋白质 36g，膳食纤维 10.2g", ["HIGH_PURINE", "HIGH_FIBER", "HIGH_K"], "每次干重 15~25g", "煮粥、打豆浆", "富含蛋白和膳食纤维", "痛风急性期避免"),
    ("绿豆", "lvdou", "ld", "肉蛋奶", 329, "碳水化合物 62g，膳食纤维 6.4g", ["HIGH_FIBER", "HIGH_K"], "每次干重 20~30g", "煮汤，不加大量糖", "杂豆类，可与主食搭配", "肾病患者注意总蛋白和钾"),
    ("核桃", "hetao", "ht", "坚果", 646, "脂肪 58.8g，蛋白质 14.9g", ["HIGH_FAT", "HIGH_FIBER", "HIGH_K"], "每天 2~3 个（约 10g）", "直接吃，选原味", "富含不饱和脂肪酸", "能量高，肥胖者少量；高钾风险者注意"),
    ("花生", "huasheng", "hs", "坚果", 567, "脂肪 49g，蛋白质 24g", ["HIGH_FAT", "HIGH_PURINE"], "每天约 10g（一小把）", "水煮或原味，不吃油炸", "植物蛋白和脂肪", "痛风急性期、高血脂者控制量"),
    ("杏仁", "xingren", "xr", "坚果", 578, "钙 248mg，脂肪 50g", ["HIGH_CA", "HIGH_FAT"], "每天约 10g（5~8 颗）", "选原味，不吃盐焗或糖衣", "含钙和健康脂肪", "能量高，控制量；苦杏仁有毒不吃"),
    ("葵花籽", "kuihuazi", "khz", "坚果", 606, "脂肪 53g，钾 562mg", ["HIGH_FAT", "HIGH_K"], "每天约 10g（一小把）", "选原味，不吃多味盐焗", "坚果种子类", "能量高，少量；高钾风险者注意"),
    ("黑芝麻", "heimazhi", "hmz", "坚果", 559, "钙 780mg，脂肪 46g", ["HIGH_CA", "HIGH_FAT"], "每天 5~10g", "炒熟撒在饭菜中或打粉", "含钙较丰富", "能量高，少量"),
    ("食盐", "shiyan", "sy", "调味品", 0, "钠 39311mg/100g", ["HIGH_NA"], "全天不超过 5g（约一啤酒瓶盖）", "出锅前再放盐，用醋、葱姜蒜提味", "调味", "高血压、肾病、心衰者严格限盐"),
    ("酱油", "jiangyou", "jy", "调味品", 63, "钠 5757mg/100g", ["HIGH_NA"], "每次 5~10ml，计入全天盐量", "蘸食或调味", "调味", "高盐，少量"),
    ("蚝油", "haoyou", "hy", "调味品", 114, "钠 4521mg/100g", ["HIGH_NA"], "每次少量", "调味", "调味", "高盐，高血压者少量"),
    ("豆瓣酱", "doubanjiang", "dbj", "调味品", 184, "钠 6012mg/100g", ["HIGH_NA"], "每次少量", "炒菜调味", "调味", "高盐，少量"),
    ("低钠盐", "dinaiyan", "dny", "调味品", 0, "用部分氯化钾替换氯化钠", ["HIGH_K"], "仍应控制在每日 5g 以内", "替代普通食盐", "帮助减少钠摄入", "服 ACEI/ARB/保钾利尿剂或肾功能不全者慎用，先咨询医生"),
    ("食用油", "shiyongyou", "syy", "调味品", 899, "脂肪 99.9g", ["HIGH_FAT"], "全天 25~30g（约 2~3 白瓷勺）", "选植物油，少煎炸，使用带刻度油壶", "必需脂肪酸来源", "能量高，肥胖、高血脂者控制"),
    ("白砂糖", "baishatang", "bst", "调味品", 400, "碳水化合物 99.9g", ["HIGH_GI"], "尽量少吃", "少加糖，警惕隐形糖", "调味", "糖友避免；肥胖者少吃"),
    ("蜂蜜", "fengmi", "fm", "调味品", 321, "碳水化合物 75.6g", ["HIGH_GI"], "尽量少吃", "温水冲服也不降糖", "天然甜味剂", "糖友不宜；1 岁内婴儿禁食"),
    ("含糖饮料", "hantangyinliao", "htyl", "饮品", 43, "每 500ml 约含糖 50g", ["HIGH_GI"], "尽量不喝", "用白开水、淡茶替代", "解渴", "糖友、肥胖、痛风者避免"),
    ("啤酒", "pijiu", "pj", "饮品", 43, "酒精 3.6g/100ml，嘌呤较高", [], "痛风、脂肪肝者不喝", "—", "含酒精饮品", "痛风、服二甲双胍/磺脲类/阿司匹林者避免"),
    ("浓肉汤", "nongroutang", "nrt", "饮品", 60, "嘌呤和钠较高", ["HIGH_PURINE", "HIGH_NA"], "痛风者不喝", "吃肉不喝汤", "传统滋补", "高尿酸、痛风、高血压者避免"),
    ("白开水", "baikaishui", "bks", "饮品", 0, "—", [], "每天 1500~1700ml，尿酸高者遵医嘱可更多", "少量多次饮用", "最好的补水方式", "心衰、肾病限水者遵医嘱"),
    ("淡茶", "dancha", "dc", "饮品", 0, "含茶多酚和咖啡因", [], "适量，不喝浓茶", "白天饮用，睡前少喝", "补水同时摄入茶多酚", "缺铁性贫血者不随餐喝浓茶；服铁剂间隔"),
    ("咖啡（无糖）", "kafei", "kf", "饮品", 2, "咖啡因约 40mg/100ml", [], "每天 1~2 杯，不加糖和奶精", "黑咖啡或加少量牛奶", "提神", "骨质疏松者适量；胃病者不空腹喝"),
]

foods = []
DRUG_SOURCE = "国家药监局核准的药品说明书（通用名整理，具体以实际药品说明书为准）"

for i, (name, pinyin, initials, category, kcal, nutrients, tags, serving, prep, benefit, caution) in enumerate(foods_raw, start=1):
    foods.append({
        "id": f"food-{i:03d}",
        "name": name,
        "pinyin": pinyin,
        "initials": initials,
        "category": category,
        "kcal": kcal,
        "nutrients": nutrients,
        "tags": tags,
        "serving": serving,
        "preparation": prep,
        "benefit": benefit,
        "caution": caution,
        "source": S_FOOD,
    })

interactions = [
    {"drugKeyword": "华法林", "foodKeyword": "菠菜|油菜|西兰花|油麦菜|上海青|动物肝脏", "severity": "moderate", "advice": "这些食物富含维生素 K，会减弱华法林抗凝效果。不要突然大量增加或减少，保持每日摄入量稳定，并按医生要求监测凝血功能。", "source": S_PHARM},
    {"drugKeyword": "他汀", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "high", "advice": "大量吃西柚或喝西柚汁可升高部分他汀（如阿托伐他汀、辛伐他汀）的血药浓度，增加肌肉损伤风险。服药期间避免大量食用，具体咨询医生或药师。", "source": S_LABEL},
    {"drugKeyword": "辛伐他汀", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "high", "advice": "避免大量食用西柚/柚子及果汁，以免增加横纹肌溶解风险。", "source": S_LABEL},
    {"drugKeyword": "阿托伐他汀", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "moderate", "advice": "避免大量食用西柚/柚子及果汁。", "source": S_LABEL},
    {"drugKeyword": "氨氯地平", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "moderate", "advice": "西柚汁可增强氨氯地平降压作用，导致血压偏低、头晕。服药期间避免大量食用。", "source": S_LABEL},
    {"drugKeyword": "硝苯地平", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "high", "advice": "避免西柚及西柚汁，以免血压骤降。", "source": S_LABEL},
    {"drugKeyword": "非洛地平", "foodKeyword": "西柚|柚子|葡萄柚", "severity": "high", "advice": "避免西柚及西柚汁。", "source": S_LABEL},
    {"drugKeyword": "二甲双胍", "foodKeyword": "啤酒|白酒|红酒|酒精", "severity": "high", "advice": "服药期间避免饮酒，酒精会增加乳酸酸中毒和低血糖风险。", "source": S_LABEL},
    {"drugKeyword": "格列美脲", "foodKeyword": "啤酒|白酒|红酒|酒精", "severity": "high", "advice": "酒精可增强降糖作用或掩盖低血糖症状，服药期间避免饮酒。", "source": S_LABEL},
    {"drugKeyword": "格列本脲", "foodKeyword": "啤酒|白酒|红酒|酒精", "severity": "high", "advice": "避免饮酒，警惕低血糖。", "source": S_LABEL},
    {"drugKeyword": "左甲状腺素", "foodKeyword": "牛奶|豆浆|豆腐|钙|铁|咖啡", "severity": "moderate", "advice": "左甲状腺素宜早晨空腹服用，与牛奶、豆浆、钙剂、铁剂间隔至少 4 小时，与咖啡间隔至少 30~60 分钟。", "source": S_LABEL},
    {"drugKeyword": "阿仑膦酸钠", "foodKeyword": "牛奶|酸奶|奶酪|钙", "severity": "moderate", "advice": "晨起空腹用一大杯白开水送服，服药后至少 30 分钟（部分剂型 60 分钟）内不要进食、喝牛奶或服钙剂，保持直立。", "source": S_LABEL},
    {"drugKeyword": "依那普利", "foodKeyword": "低钠盐|香蕉|橙子|猕猴桃|土豆|菠菜", "severity": "moderate", "advice": "ACEI 类降压药可升高血钾；大量高钾食物或含钾低钠盐会增加高钾血症风险，尤其肾功能不全者。请定期复查血钾并咨询医生。", "source": S_LABEL},
    {"drugKeyword": "卡托普利", "foodKeyword": "低钠盐|香蕉|橙子|猕猴桃|土豆|菠菜", "severity": "moderate", "advice": "注意高钾食物和低钠高钾盐的摄入，遵医嘱监测血钾。", "source": S_LABEL},
    {"drugKeyword": "缬沙坦", "foodKeyword": "低钠盐|香蕉|橙子|猕猴桃|土豆|菠菜", "severity": "moderate", "advice": "ARB 类降压药可升高血钾，避免大量高钾食物，慎用含钾低钠盐，遵医嘱复查血钾。", "source": S_LABEL},
    {"drugKeyword": "氯沙坦", "foodKeyword": "低钠盐|香蕉|橙子|猕猴桃|土豆|菠菜", "severity": "moderate", "advice": "注意高钾食物和含钾低钠盐，遵医嘱监测血钾。", "source": S_LABEL},
    {"drugKeyword": "螺内酯", "foodKeyword": "低钠盐|香蕉|橙子|猕猴桃|土豆|菠菜", "severity": "high", "advice": "螺内酯为保钾利尿剂，与高钾食物或含钾低钠盐同用可致高钾血症，请遵医嘱监测血钾。", "source": S_LABEL},
    {"drugKeyword": "阿司匹林", "foodKeyword": "啤酒|白酒|红酒|酒精", "severity": "moderate", "advice": "饮酒会增加胃肠道出血风险，服药期间尽量不饮酒。", "source": S_LABEL},
    {"drugKeyword": "硫酸亚铁|琥珀酸亚铁|铁剂", "foodKeyword": "浓茶|茶|咖啡|牛奶|钙", "severity": "moderate", "advice": "铁剂与浓茶、咖啡、牛奶、钙剂同服会减少铁吸收，建议间隔 1~2 小时；可搭配富含维生素 C 的食物。", "source": S_LABEL},
    {"drugKeyword": "左氧氟沙星", "foodKeyword": "牛奶|酸奶|钙|铁|锌", "severity": "moderate", "advice": "牛奶、钙剂、铁剂等可影响喹诺酮类抗菌药吸收，服药前后间隔 2 小时以上。", "source": S_LABEL},
    {"drugKeyword": "二甲双胍", "foodKeyword": "蜂蜜|白砂糖|含糖饮料|荔枝|龙眼", "severity": "moderate", "advice": "服用降糖药期间仍应限制添加糖和含糖饮料，以免血糖波动。", "source": S_DM},
]

meal_templates = {
    "hypertension": {"breakfast": "燕麦牛奶粥 + 水煮蛋 1 个 + 凉拌黄瓜（少盐少油）", "lunch": "糙米饭 + 清蒸鱼 + 蒜蓉西兰花 + 西红柿蛋汤（不放盐或少放盐）", "dinner": "杂粮饭 + 香菇炒油菜（少油少盐）+ 北豆腐炖白菜", "snack": "苹果 1 个或低脂无糖酸奶 1 杯", "tips": "全天食盐 <5 克；用限盐勺；少喝汤底和菜汤。"},
    "diabetes_t2": {"breakfast": "纯燕麦片 40g + 无糖牛奶 250ml + 水煮蛋 1 个", "lunch": "糙米杂粮饭（一拳）+ 清蒸鸡胸肉 + 清炒油麦菜 + 凉拌木耳", "dinner": "荞麦面 + 瘦肉 + 青菜 + 豆腐", "snack": "两餐之间：草莓 100g 或苹果半个", "tips": "主食定量，先菜后肉再主食；不喝果汁和含糖饮料。"},
    "hyperlipidemia": {"breakfast": "全麦面包 1~2 片 + 低脂牛奶 + 水煮蛋（蛋黄按医嘱）", "lunch": "糙米饭 + 清蒸三文鱼 + 蒜蓉西兰花 + 凉拌黄瓜", "dinner": "小米粥 + 香菇青菜 + 北豆腐 + 瘦肉少量", "snack": "原味坚果一小把（约 10g）或苹果", "tips": "烹调油每天 20~25 克，少吃肥肉、油炸和糕点。"},
    "gout": {"breakfast": "低脂牛奶 250ml + 水煮蛋 1 个 + 馒头半个", "lunch": "米饭 + 鸡胸肉炒青椒 + 清炒冬瓜 + 西红柿汤", "dinner": "小米粥 + 蒸蛋羹 + 凉拌黄瓜 + 青菜", "snack": "樱桃 100g 或苹果；每天饮水 2000~3000ml", "tips": "避免动物内脏、浓肉汤、沙丁鱼、啤酒和含糖饮料。"},
    "ckd": {"breakfast": "低蛋白主食（遵医嘱）+ 藕粉或麦淀粉类主食 + 少量鸡蛋", "lunch": "米饭 + 焯水青菜 + 清蒸鱼（量按医嘱）", "dinner": "粉丝炖白菜 + 少量瘦肉（量按医嘱）", "snack": "苹果半个（血钾高时遵医嘱）", "tips": "此模板仅为示例，蛋白质、钾、磷的限量请严格按照医生或营养师方案。"},
    "chd": {"breakfast": "燕麦牛奶粥 + 水煮蛋 1 个 + 苹果", "lunch": "糙米饭 + 清蒸鱼 + 清炒油菜 + 香菇豆腐", "dinner": "杂粮饭 + 西红柿炒蛋（少油少盐）+ 凉拌芹菜", "snack": "无糖酸奶或少量原味坚果", "tips": "低盐低脂，每餐七八分饱，戒烟限酒。"},
    "osteoporosis": {"breakfast": "低脂牛奶 250ml + 全麦面包 + 水煮蛋 + 黑芝麻少量", "lunch": "米饭 + 香煎豆腐 + 清炒油菜 + 芝麻拌菠菜", "dinner": "小米粥 + 无糖酸奶 + 清蒸鱼 + 上海青", "snack": "低脂奶或酸奶，必要时遵医嘱补钙和维生素 D", "tips": "每天奶 300~500 克，多晒太阳，少盐戒烟限酒。"},
    "obesity": {"breakfast": "纯燕麦片 30g + 低脂牛奶 200ml + 鸡蛋 1 个", "lunch": "杂粮饭半碗 + 清蒸鱼/鸡胸肉 + 两大份少油蔬菜", "dinner": "蒸红薯 1 小块 + 豆腐 + 大份蔬菜 + 少量瘦肉", "snack": "黄瓜或小番茄；饥饿时先喝水", "tips": "调整进餐顺序为菜→肉→主食，细嚼慢咽，不吃夜宵。"},
}

followup_templates = [
    {"title": "糖化血红蛋白", "dept": "内分泌科", "advanceDays": 3, "note": "反映近 2~3 个月平均血糖，一般每 3 个月复查一次。"},
    {"title": "空腹及餐后血糖", "dept": "内分泌科", "advanceDays": 1, "note": "按医生要求空腹抽血，携带血糖记录。"},
    {"title": "血压复诊与监测", "dept": "心血管内科", "advanceDays": 3, "note": "携带近一周早晚血压记录；测量前静坐 5 分钟。"},
    {"title": "血脂四项", "dept": "心血管内科", "advanceDays": 3, "note": "检查前 3 天清淡饮食，空腹 8~12 小时。"},
    {"title": "肝肾功能", "dept": "内科", "advanceDays": 3, "note": "空腹抽血；长期服药者按医生要求定期监测。"},
    {"title": "尿常规 / 尿微量白蛋白", "dept": "肾内科", "advanceDays": 3, "note": "留取晨尿中段，具体遵医嘱。"},
    {"title": "血尿酸", "dept": "内分泌科 / 风湿免疫科", "advanceDays": 3, "note": "空腹抽血；检查前避免大量饮酒和高嘌呤饮食。"},
    {"title": "肾功能与电解质（含血钾）", "dept": "肾内科", "advanceDays": 3, "note": "服用 ACEI/ARB、利尿剂或肾病者尤其重要。"},
    {"title": "心电图 / 心脏彩超", "dept": "心血管内科", "advanceDays": 3, "note": "携带既往报告对比。"},
    {"title": "骨密度检查", "dept": "骨科 / 内分泌科", "advanceDays": 7, "note": "一般每 1~2 年复查，遵医嘱。"},
    {"title": "眼底检查", "dept": "眼科", "advanceDays": 3, "note": "糖尿病、高血压患者建议每年检查一次。"},
    {"title": "体重与腰围自测", "dept": "自我监测", "advanceDays": 0, "note": "每月固定时间测量并记录。"},
]

# ---- merge additional curated content -------------------------------------
_existing_food_names = {f["name"] for f in foods}
for _f in foods_extra:
    name, py, ini, cat, kcal, nut, tags, serving, prep, benefit, caution = _f
    if name in _existing_food_names:
        continue
    _existing_food_names.add(name)
    if any("\u4e00" <= ch <= "\u9fff" for ch in py):
        py = "helanzidou" if name == "荷兰豆" else "".join(c for c in py if c.isascii())
    foods.append({
        "id": f"food-{len(foods) + 1:03d}", "name": name, "pinyin": py, "initials": ini, "category": cat,
        "kcal": kcal, "nutrients": nut, "tags": tags, "serving": serving, "preparation": prep,
        "benefit": benefit, "caution": caution, "source": S_FOOD,
    })

# fix a few nutrient strings that were entered with placeholders in the first pass
_fix = {
    "西兰花": "钾约 300mg，维生素 C 约 50mg",
    "鲜香菇": "钾约 300mg（鲜），膳食纤维丰富",
    "菠菜": "钾 311mg，叶酸 194μg，维生素 K 含量较高",
}
for _f in foods:
    if _f["name"] in _fix:
        _f["nutrients"] = _fix[_f["name"]]
    if _f["name"] == "荷兰豆":
        _f["pinyin"], _f["initials"] = "helandou", "hld"

_seen_advice = {i["drugKeyword"] + "|" + i["foodKeyword"] for i in interactions}
for kw, food_kw, sev, advice, src in interactions_extra:
    key = kw + "|" + food_kw
    if key in _seen_advice:
        continue
    _seen_advice.add(key)
    interactions.append({"drugKeyword": kw, "foodKeyword": food_kw, "severity": sev, "advice": advice, "source": src})

_fu_titles = {t["title"] for t in followup_templates}
for t in followups_extra:
    if t["title"] not in _fu_titles:
        followup_templates.append(t)
        _fu_titles.add(t["title"])

# drugs: extra general-name reference entries; all must carry a source
for _d in drugs:
    _d.setdefault("source", DRUG_SOURCE if "DRUG_SOURCE" in globals() else "国家药监局核准的药品说明书（通用名整理，具体以实际药品说明书为准）")

if "foods_extra" in globals():
    pass

data = {
    "meta": {
        "version": 1,
        "updatedAt": "2026-12-29",
        "disclaimer": "本应用提供健康管理辅助，不构成医疗建议，不能替代医生诊疗。用药调整请咨询医生或药师。",
        "sources": [{"id": i, "title": t} for i, t in source_names],
        "review": {
            "status": "structured_review_completed_professional_signoff_pending",
            "reviewedOn": "2026-12-29",
            "checks": ["source_present", "required_fields", "duplicate_names", "tag_vocabulary", "counts_vs_plan"],
            "note": "已完成结构化校对与来源核对；正式发布前仍需执业药师、临床医师、营养师签字确认。",
        },
    },
    "conditions": [
        {"code": c["code"], "name": c["name"], "summary": c["summary"],
         "rules": [{"level": lv, "title": t, "content": ct, "source": s} for lv, t, ct, s in c["rules"]]}
        for c in conditions
    ],
    "foods": foods,
    "drugs": drugs,
    "interactions": interactions,
    "mealTemplates": [{"condition": k, **v} for k, v in meal_templates.items()],
    "followupTemplates": followup_templates,
}

here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "content.json")
with open(out, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
print(f"wrote {out}: {len(conditions)} conditions, {len(foods)} foods, {len(drugs)} drugs, {len(interactions)} interactions, {len(followup_templates)} followup templates")
