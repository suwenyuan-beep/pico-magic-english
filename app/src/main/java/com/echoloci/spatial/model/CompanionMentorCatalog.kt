package com.echoloci.spatial.model

/**
 * Mood states mapped to the verified sprite suffixes in `assets/duel_sprites/{id}_{suffix}.webp`.
 */
enum class CompanionMood(val spriteSuffix: String, val damagedSpriteSuffix: String) {
    IDLE("idle", "idle_damaged"),
    HAPPY("taunt", "attack_damaged"),
    PROUD("attack", "hit_damaged"),
    ANGRY("attack", "attack_damaged"),
    HURT("hit", "hit_damaged"),
    SHY_DEFEAT("hit", "defeat"),
}

/**
 * Paired subtitle text, pre-generated Qwen3-TTS asset path (`assets/companion_voices/{id}/...mp3`),
 * and facial/pose mood for a companion mentor utterance.
 */
data class CompanionVoiceLine(
    val text: String,
    val assetPath: String,
    val mood: CompanionMood,
)

data class CompanionMentorSpec(
    val id: String,
    val nameZh: String,
    val titleZh: String,
    val personalityTag: String,
    val accentHex: Long,
    val defaultUnlocked: Boolean,
    val unlockHint: String,
    val isUnlockedByStats: (EchoLociUiState) -> Boolean,
    val splashIntroLine: String,
    val greetingLine: String,
    val dueNudgeLine: String,
    val goalDoneLine: String,
    val tapLines: List<String>,
    val studyStartLine: String,
    val studyPraiseLines: List<String>,
    val studyGoalLine: String,
    val burstShyLine: String,
    val burstTapLines: List<String>,
) {
    fun spriteAssetPath(mood: CompanionMood, damaged: Boolean = false): String {
        val suffix = if (damaged) mood.damagedSpriteSuffix else mood.spriteSuffix
        return "duel_sprites/${id}_${suffix}.webp"
    }

    fun voiceAssetPath(event: String, index: Int = 1): String =
        "companion_voices/$id/${event}_$index.mp3"
}

/**
 * Full 13-character Magical Girl Companion roster for the Home screen & immersive room roaming.
 * Every ID maps 1:1 to verified sprites in `app/src/main/assets/duel_sprites/` and Qwen3-TTS
 * voice clips in `app/src/main/assets/companion_voices/{id}/`.
 */
object CompanionMentorCatalog {

    val ALL: List<CompanionMentorSpec> = listOf(
        CompanionMentorSpec(
            id = "lina",
            nameZh = "莉娜",
            titleZh = "晨曦花语学妹",
            personalityTag = "活力元气",
            accentHex = 0xFFF59E0B,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "前辈！今天也按时赴约啦，我会一直陪着你元气满满地变强哦！",
            dueNudgeLine = "别有压力哦前辈，哪怕先复习五个词，也是超级棒的进步呀！",
            goalDoneLine = "辛苦啦前辈！今日目标已经圆满完成，好好放松一下眼睛吧！",
            tapLines = listOf(
                "连续打卡的每一天，都在悄悄让前辈变得更厉害呢！",
                "忘了词义也没关系，再大声念一遍就会牢牢记住啦！",
                "加油前辈！我为你调好了记忆清醒魔药哦～",
            ),
            studyStartLine = "前辈加油，大声开口跟读吧！",
            studyPraiseLines = listOf(
                "耶！又记住一个词啦！",
                "前辈太稳了，节奏超棒的！",
            ),
            studyGoalLine = "太棒啦！今日目标全部达成！",
            burstShyLine = "呀啊！前、前辈你干嘛一直戳人家啦？！外套都破掉了……呜、不许盯着我看啦！",
            burstTapLines = listOf(
                "呀啊！前、前辈别再戳啦，人家手都快遮不住了啦！",
                "呜……前辈怎么这么坏呀，脸都红得冒烟了啦……",
                "等、等一下嘛前辈！快去点开始学习，不许再盯着我看了！",
            ),
        ),
        CompanionMentorSpec(
            id = "yukino",
            nameZh = "雪乃",
            titleZh = "霜华剑咒学姐",
            personalityTag = "傲娇督学",
            accentHex = 0xFF93C5FD,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "哼，终于肯来学习了？今天的进度我可会盯着看的。",
            dueNudgeLine = "喂！这么多待复习词放着不管，是想等它们全忘光吗！",
            goalDoneLine = "勉、勉强算你合格吧……好啦，其实今天表现非常厉害。",
            tapLines = listOf(
                "别老戳我了，快点右边的开始学习啦！",
                "才不是特意等你的，只是顺路巡视一下词库而已。",
                "如果今天全对的话，明天我再夸你一句。",
            ),
            studyStartLine = "哼，开始了就给我大声念出来！",
            studyPraiseLines = listOf(
                "还、还算不错嘛！",
                "连对这么多，有点本事嘛！",
            ),
            studyGoalLine = "今日目标达成啦！哼，真厉害。",
            burstShyLine = "呀啊！笨、笨蛋你戳够了没有啊？！外套扣子全崩开了……不许看，快闭眼！",
            burstTapLines = listOf(
                "呀啊！你、你个大笨蛋还敢戳？！衣服都要掉下来了啦！",
                "不、不许看！脸都红透了……快点去背单词别管我啦！",
                "呜……真是讨厌死了……等我整理好衣服再找你算账！",
            ),
        ),
        CompanionMentorSpec(
            id = "momona",
            nameZh = "桃奈",
            titleZh = "樱舞音律偶像",
            personalityTag = "甜酷俏皮",
            accentHex = 0xFFF472B6,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "哒哒～桃奈登场！前辈，今天的英语发音也要像魔法音符一样动听哦！",
            dueNudgeLine = "哎呀，复习清单鼓起来啦，快帮它们瘦瘦身嘛～",
            goalDoneLine = "满分通关！桃奈给你颁一枚闪亮亮的纯金偶像徽章！",
            tapLines = listOf(
                "点词牌上的小喇叭听标准发音，跟着桃奈一起打节拍念！",
                "嘻嘻，一挑一词咒对决里可别手下留情哦！",
                "前辈认真背单词的样子，在舞台聚光灯下超帅的！",
            ),
            studyStartLine = "音乐响起，跟上节拍开口念吧！",
            studyPraiseLines = listOf(
                "完美踩拍，又记一词！",
                "安可连击，太闪耀啦！",
            ),
            studyGoalLine = "满分谢幕！今日目标达成！",
            burstShyLine = "呀啊！前、前辈不许一直戳偶像啦！打歌服都要滑下来了……不许拍照，快转过头去呀！",
            burstTapLines = listOf(
                "呀啊！前、前辈不许再戳了啦，打歌服真的撑不住了呀！",
                "呜哇……偶像的秘密造型被看光了啦，脸烫死了……",
                "前辈快把视线移开嘛，人家要先整理好衣服才能演出呀！",
            ),
        ),
        CompanionMentorSpec(
            id = "claudie",
            nameZh = "克劳蒂",
            titleZh = "星穹知性学霸",
            personalityTag = "温柔知性",
            accentHex = 0xFF38BDF8,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "你好呀！今天的词库征途，就由我来陪你稳步推进吧。",
            dueNudgeLine = "前方有几组待复习的词咒需要巩固，我们先整理好它们吧！",
            goalDoneLine = "今日学习大获全胜！坚持不懈的你，真的超级可靠呢。",
            tapLines = listOf(
                "每一次词汇测试，都是把记忆打磨得更牢固的好机会哦。",
                "稳扎稳打，每天一点积累，很快就能惊艳自己呢。",
                "我已经准备好笔记啦，点击开始学习随时出发吧！",
            ),
            studyStartLine = "准备就绪，开口跟读开始咯！",
            studyPraiseLines = listOf(
                "精准掌握，又记一词！",
                "记忆曲线超稳，继续加油！",
            ),
            studyGoalLine = "太棒了，今日目标圆满完成！",
            burstShyLine = "呀啊！等、等一下！一直戳我会违反安全准则的……衬衫领口都歪掉了，快移开视线啦！",
            burstTapLines = listOf(
                "呀……请、请不要再戳啦，衬衫纽扣真的扣不上了……",
                "这、这种互动完全超出学习范围了啦……快别看我了！",
                "呜……你再这样捉弄我，我、我就不帮你记笔记了哦！",
            ),
        ),
        CompanionMentorSpec(
            id = "vivian",
            nameZh = "薇薇安",
            titleZh = "绯红秘术魔女",
            personalityTag = "魅惑慵懒",
            accentHex = 0xFFA78BFA,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "哎呀，你终于来啦亲爱的……今天想和姐姐一起解锁哪些词咒呢？",
            dueNudgeLine = "有几个旧词咒在轻轻闪烁哦，可别把姐姐教过的词忘掉呀。",
            goalDoneLine = "太厉害了小可爱！今天学会的词，全都变成超迷人的魔法了呢。",
            tapLines = listOf(
                "试试识物学词吧，现实里的杯子和键盘都能贴上魔法玉牌哦。",
                "记住一个词的感觉，就像解开姐姐藏好的秘密一样呢～",
                "再靠近一点听发音，姐姐保证你一遍就能记住哦。",
            ),
            studyStartLine = "来吧亲爱的，开口读给姐姐听～",
            studyPraiseLines = listOf(
                "真乖，又记住一个呢。",
                "哇哦，连着记住这么多，好厉害呀。",
            ),
            studyGoalLine = "今日目标达成，姐姐奖励你一个赞～",
            burstShyLine = "啊嗯！坏孩子，竟然趁机一直戳姐姐……裙子都要滑下来了，你可真大胆得让人脸红呢！",
            burstTapLines = listOf(
                "啊嗯……还、还戳呀小坏蛋，姐姐这副样子真的会害羞的啦……",
                "讨厌……眼睛往哪儿看呢亲爱的，连姐姐都要招架不住了呢……",
                "好啦好啦别闹了嘛，再欺负姐姐，今晚可要罚你多背词哦～",
            ),
        ),
        CompanionMentorSpec(
            id = "serena",
            nameZh = "塞蕾娜",
            titleZh = "苍岚剑咒法师",
            personalityTag = "飒爽剑士",
            accentHex = 0xFF34D399,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "目视前方，精神不错。今天也一口气斩落这批词咒吧！",
            dueNudgeLine = "待复习队列已经集结完毕，花三分钟把它们全部清空。",
            goalDoneLine = "干脆利落！今日任务全胜通关，剑锋又锐利了一分。",
            tapLines = listOf(
                "念错也没关系，大声说出来就已经赢过一半人了。",
                "发声要果断干脆，像挥剑一样把例句读出来。",
                "保持这份专注，今天也要拿下所有金色词咒。",
            ),
            studyStartLine = "拔剑出鞘，开口跟读吧！",
            studyPraiseLines = listOf(
                "干脆利落，拿下一词！",
                "连击漂亮，不要停下！",
            ),
            studyGoalLine = "全胜收官，今日目标达成！",
            burstShyLine = "唔！喂、你这家伙一直戳哪里呢？！战袍的系带都崩开了……快转过去不许看！",
            burstTapLines = listOf(
                "唔！手、手拿开！战袍都已经散成这样了你还戳？！",
                "不、不许盯着我看！把注意力给我放回词咒上去！",
                "真是拿你没办法……别再欺负我了，快去开始学习啦！",
            ),
        ),
        CompanionMentorSpec(
            id = "deepia",
            nameZh = "蒂皮娅",
            titleZh = "深海渊识魔女",
            personalityTag = "冷静理性",
            accentHex = 0xFF818CF8,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "知识的深海浩瀚无垠。今天，也一起潜入词根的奥秘吧。",
            dueNudgeLine = "深海暗流会带走松懈的记忆，建议立刻打捞待复习词咒。",
            goalDoneLine = "今日数据已全部写入长期记忆库，你的效率令人赞叹。",
            tapLines = listOf(
                "真正掌握的词，不需要翻译也能在脑海中直接浮现画面。",
                "监测到你的词汇缓存正在稳定扩张。",
                "保持这份深邃的专注，整个词库终将臣服于你。",
            ),
            studyStartLine = "记忆写入启动，开始跟读。",
            studyPraiseLines = listOf(
                "写入成功，效率极佳。",
                "连续命中，记忆留存率飙升。",
            ),
            studyGoalLine = "今日目标达成，运算完美。",
            burstShyLine = "警、警告！高频触碰导致系统过热……我的礼服破损了，快、快停止扫描我啊！",
            burstTapLines = listOf(
                "警、警告！请停止重复触碰，服装完整度已经归零了啦……",
                "唔……核心温度持续飙升……快、快移开你的视觉传感器！",
                "算、算力要紊乱了……请立刻去背单词，别再盯着我了！",
            ),
        ),
        CompanionMentorSpec(
            id = "aurelia",
            nameZh = "奥蕾莉亚",
            titleZh = "圣辉首席导师",
            personalityTag = "威严督导",
            accentHex = 0xFFE8C468,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "欢迎回到星穹学院。今天，也随本皇点亮新的金色词咒吧。",
            dueNudgeLine = "待复习的词咒正在等待巩固，趁记忆温热，立刻重温一轮吧。",
            goalDoneLine = "今日目标全部达成！你的词咒共鸣，果然配得上王冠的认可。",
            tapLines = listOf(
                "轻声念出英文词咒，声音会让海马体牢牢铭记它。",
                "要不要去词咒防卫战，检验一下你今日的锋芒？",
                "每一枚记住的单词，都是星穹图书馆里一颗不灭的星。",
            ),
            studyStartLine = "准备好了吗？开口跟读，开始今天的修行。",
            studyPraiseLines = listOf(
                "漂亮，又铭记一词！",
                "气势如虹，继续保持这份节奏！",
            ),
            studyGoalLine = "今日目标达成！干得漂亮！",
            burstShyLine = "呀啊！你、你竟敢一直戳本皇？！圣装都散开了……快、快移开视线！",
            burstTapLines = listOf(
                "住、住手……本皇现在这副模样，不许你再碰了啦！",
                "唔……别、别一直盯着女皇看啊，脸都烫得不行了……",
                "再、再戳本皇的话……就罚你立刻去背五十个词咒！",
            ),
        ),
        CompanionMentorSpec(
            id = "kaede",
            nameZh = "枫",
            titleZh = "绯樱狐耳巫女",
            personalityTag = "软萌灵动",
            accentHex = 0xFFFB7185,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "嘻嘻，欢迎回来呀！今天要把哪一批难词收进神社呢？",
            dueNudgeLine = "哎呀，遗忘小妖怪又跑出来啦，快去复习把它们统统赶跑吧！",
            goalDoneLine = "耶！今日修行全胜收官，小狐狸给你送上满分好运符！",
            tapLines = listOf(
                "去词咒防卫战和小狐狸并肩作战吧，口吐金字超好玩的！",
                "遇到长难词别害怕，拆开音节跟着我一起念出来呀！",
                "你的干劲我收到了，快开始今天的第一组词咒吧！",
            ),
            studyStartLine = "小狐狸陪你一起，大声跟读吧！",
            studyPraiseLines = listOf(
                "好耶，又记住一个啦！",
                "哇，连记这么多，太厉害啦！",
            ),
            studyGoalLine = "今日目标通关，你最棒啦！",
            burstShyLine = "呜呀！别、别再一直戳小狐狸啦！巫女服的丝带全散开了……耳朵都要烧起来了啦！",
            burstTapLines = listOf(
                "呜呀！别、别再欺负小狐狸啦，衣领都歪得拉不回来了啦……",
                "尾巴和耳朵都红透了……你、你快别盯着人家看嘛！",
                "呜呜……再戳的话小狐狸就要躲进神社里不出来咯！",
            ),
        ),
        CompanionMentorSpec(
            id = "remi",
            nameZh = "蕾米",
            titleZh = "绯夜哥特女仆",
            personalityTag = "优雅乖巧",
            accentHex = 0xFFE11D48,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "欢迎回来，主人。蕾米已经为您备好今日的词咒清单了哦。",
            dueNudgeLine = "主人，按遗忘曲线推算，现在复习这批旧词效率最高呢。",
            goalDoneLine = "效率无可挑剔呢主人，请享用蕾米为您准备的红茶吧。",
            tapLines = listOf(
                "算法已经为您算好了最佳复习时机，照着节奏来就好哦。",
                "开启随机彩色词牌，大脑对新鲜色彩的记忆留存率会更高呢。",
                "想要检验掌握程度的话，测验模式刷一遍立竿见影哦。",
            ),
            studyStartLine = "主人，请开始今日的跟读吧。",
            studyPraiseLines = listOf(
                "真出色，又记住一词呢。",
                "主人好厉害，节奏非常完美哦。",
            ),
            studyGoalLine = "恭喜主人，今日目标圆满达成！",
            burstShyLine = "呀啊！主、主人请不要一直戳蕾米啦……女仆围裙都散开了，真、真是太害羞了！",
            burstTapLines = listOf(
                "呀……主、主人请别再碰蕾米了，制服都已经散开了啦……",
                "呜……被主人一直这样看着，蕾米的心跳得好快……",
                "请、请主人先去背单词好不好，让蕾米整理一下围裙嘛……",
            ),
        ),
        CompanionMentorSpec(
            id = "freya",
            nameZh = "芙蕾雅",
            titleZh = "冰雪星辰法师",
            personalityTag = "冷艳严师",
            accentHex = 0xFF60A5FA,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "专注呼吸。今天的新词，必须全部刻进脑海。",
            dueNudgeLine = "待复习词咒已经积压了。立刻开始巩固，不许偷懒。",
            goalDoneLine = "干得不错。保持这份冷静与节奏，考研四六级都不在话下。",
            tapLines = listOf(
                "不要只用眼睛扫过，开口跟读才是词咒生效的关键。",
                "把难记的生词钉进记忆宫殿，遗忘就追不上你。",
                "今天的发音比昨天更干脆了，继续保持。",
            ),
            studyStartLine = "集中精神，开口跟读。",
            studyPraiseLines = listOf(
                "不错，记住了一个。",
                "节奏很稳，继续推进。",
            ),
            studyGoalLine = "今日目标完成，值得称赞。",
            burstShyLine = "唔……住手！戳、戳这么多次干什么？！冰霜披风都破了……不许直视本帝！",
            burstTapLines = listOf(
                "唔……都说了不许再碰了，寒霜披风快遮不住了啦……",
                "明明这么冷，为什么被你盯着脸这么烫……快转过去！",
                "再敢乱戳本帝……就、就把你冻成冰雕，快去背单词！",
            ),
        ),
        CompanionMentorSpec(
            id = "qingyi",
            nameZh = "青衣",
            titleZh = "青瓷书阁仙子",
            personalityTag = "古风温婉",
            accentHex = 0xFF2DD4BF,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "茶已温好，书页已展，今日不妨静心品读二十个词。",
            dueNudgeLine = "案头积了几枚待温习的旧词牌，先理顺它们再启新篇吧。",
            goalDoneLine = "日积月累，水滴石穿。公子今日功课已圆满。",
            tapLines = listOf(
                "生词本里的词，都是最值得反复打磨的璞玉。",
                "把词牌摆在记忆宫殿里，过目便成风景。",
                "不疾不徐，发音清晰比语速更重要。",
            ),
            studyStartLine = "静心凝神，请随我开口跟读。",
            studyPraiseLines = listOf(
                "清越动听，又记一词。",
                "行云流水，公子好记性。",
            ),
            studyGoalLine = "功课圆满，今日目标达成。",
            burstShyLine = "呀……公、公子怎可如此顽皮一直轻触？！霓裳系带竟松开了……快请回避呀！",
            burstTapLines = listOf(
                "呀……公子休得再轻触啦，霓裳衣襟都拢不住了……",
                "非礼勿视呀公子……再这般凝望，青衣实在无地自容了……",
                "呜……公子莫要再打趣了，快随青衣静心读词吧……",
            ),
        ),
        CompanionMentorSpec(
            id = "lunaria",
            nameZh = "露娜莉亚",
            titleZh = "绯月占星魔导",
            personalityTag = "神秘优雅",
            accentHex = 0xFFC084FC,
            defaultUnlocked = true,
            unlockHint = "默认解锁",
            isUnlockedByStats = { true },
            splashIntroLine = "欢迎来到魔法英语",
            greetingLine = "月影流转，星轨已为你排好今日的词咒序列。",
            dueNudgeLine = "月相提醒我，有几个旧词咒的光芒快黯淡了，快去唤醒它们吧。",
            goalDoneLine = "今晚的星图格外璀璨，你已经圆满完成今日的修行啦。",
            tapLines = listOf(
                "星辰从不急躁，每天二十词，足以跨越整片词海。",
                "累了的话，去词咒特工里用双手词咒轰飞字母放松一下吧。",
                "我一直在凝望着你的进度呢，别让我失望哦。",
            ),
            studyStartLine = "聆听星海的低语，开口跟读吧。",
            studyPraiseLines = listOf(
                "真棒，星辉又亮了一颗。",
                "连绵如星轨，节奏太美了。",
            ),
            studyGoalLine = "星图圆满，今日目标达成啦！",
            burstShyLine = "呀啊……等、等等！怎么一直戳祭司呀……月光轻纱都滑落了，快闭上眼睛啦！",
            burstTapLines = listOf(
                "呀……别、别再戳了啦，月光轻纱都要彻底滑下去了……",
                "星象从来没预言过会被你这样捉弄……真是太令人害羞了……",
                "呜……快把视线移回典籍上吧，不要一直看着祭司呀……",
            ),
        ),
    )

    fun byId(id: String?): CompanionMentorSpec =
        ALL.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: ALL.first()

    fun isUnlocked(spec: CompanionMentorSpec, state: EchoLociUiState): Boolean =
        spec.defaultUnlocked ||
            state.settings.unlockedCompanionIds.contains(spec.id) ||
            spec.isUnlockedByStats(state)

    fun learnedCount(state: EchoLociUiState): Int =
        state.cardsById.values.count { it.reps > 0 || it.state != com.echoloci.fsrs.CardState.NEW }

    fun masteredCount(state: EchoLociUiState): Int =
        state.cardsById.values.count {
            it.state == com.echoloci.fsrs.CardState.REVIEW && it.stability >= 7.0
        }

    fun myVocabCount(state: EchoLociUiState): Int =
        state.cardsById.values.count { it.isKeyWord }

    fun dueCount(state: EchoLociUiState): Int {
        val nowMs = System.currentTimeMillis()
        val bookWordIds = state.wordsByBook[state.settings.selectedBookId]?.mapTo(HashSet()) { it.id }
            ?: return 0
        return bookWordIds.count { wid ->
            val c = state.cardsById[wid] ?: return@count false
            c.state != com.echoloci.fsrs.CardState.NEW && c.dueEpochMs in 1L..nowMs
        }
    }

    fun splashIntroVoiceLine(spec: CompanionMentorSpec): CompanionVoiceLine =
        CompanionVoiceLine(
            text = spec.splashIntroLine,
            assetPath = spec.voiceAssetPath("splash_intro", 1),
            mood = CompanionMood.HAPPY,
        )

    fun welcomeVoiceLine(spec: CompanionMentorSpec, state: EchoLociUiState): CompanionVoiceLine {
        val due = dueCount(state)
        val goal = state.settings.dailyGoal.coerceAtLeast(1)
        return when {
            state.settings.todayStudiedCount >= goal -> CompanionVoiceLine(
                text = spec.goalDoneLine,
                assetPath = spec.voiceAssetPath("welcome_done", 1),
                mood = CompanionMood.PROUD,
            )
            due >= 8 -> CompanionVoiceLine(
                text = spec.dueNudgeLine,
                assetPath = spec.voiceAssetPath("welcome_due", 1),
                mood = CompanionMood.ANGRY,
            )
            state.settings.todayStudiedCount > 0 -> CompanionVoiceLine(
                text = spec.greetingLine,
                assetPath = spec.voiceAssetPath("welcome", 1),
                mood = CompanionMood.HAPPY,
            )
            else -> CompanionVoiceLine(
                text = spec.greetingLine,
                assetPath = spec.voiceAssetPath("welcome", 1),
                mood = CompanionMood.IDLE,
            )
        }
    }

    fun tapVoiceLine(spec: CompanionMentorSpec, tapIndex: Int): CompanionVoiceLine {
        val size = spec.tapLines.size.coerceAtLeast(1)
        val idx = ((tapIndex % size) + size) % size
        val text = spec.tapLines.getOrElse(idx) { spec.greetingLine }
        // Cycle through 3 distinct intact sprites: taunt -> attack -> hit
        val mood = when (idx % 3) {
            0 -> CompanionMood.HAPPY
            1 -> CompanionMood.PROUD
            else -> CompanionMood.HURT
        }
        return CompanionVoiceLine(
            text = text,
            assetPath = spec.voiceAssetPath("tap", idx + 1),
            mood = mood,
        )
    }

    fun burstTapVoiceLine(spec: CompanionMentorSpec, tapIndex: Int): CompanionVoiceLine {
        val size = spec.burstTapLines.size.coerceAtLeast(1)
        val idx = ((tapIndex % size) + size) % size
        val text = spec.burstTapLines.getOrElse(idx) { spec.burstShyLine }
        // Cycle through 3 distinct damaged/shy sprites: hit_damaged -> attack_damaged -> defeat
        val mood = when (idx % 3) {
            0 -> CompanionMood.HURT
            1 -> CompanionMood.HAPPY
            else -> CompanionMood.SHY_DEFEAT
        }
        return CompanionVoiceLine(
            text = text,
            assetPath = spec.voiceAssetPath("burst_tap", idx + 1),
            mood = mood,
        )
    }

    fun studyStartVoiceLine(spec: CompanionMentorSpec): CompanionVoiceLine =
        CompanionVoiceLine(
            text = spec.studyStartLine,
            assetPath = spec.voiceAssetPath("study_start", 1),
            mood = CompanionMood.HAPPY,
        )

    fun studyPraiseVoiceLine(
        spec: CompanionMentorSpec,
        sessionCount: Int,
        todayTotal: Int,
        dailyGoal: Int,
    ): CompanionVoiceLine {
        if (dailyGoal > 0 && todayTotal == dailyGoal) {
            return CompanionVoiceLine(
                text = spec.studyGoalLine,
                assetPath = spec.voiceAssetPath("study_goal", 1),
                mood = CompanionMood.PROUD,
            )
        }
        val isStreak = sessionCount >= 4 && (sessionCount == 5 || sessionCount == 10 || sessionCount % 4 == 0)
        val praiseIdx = if (isStreak && spec.studyPraiseLines.size >= 2) 1 else 0
        val text = spec.studyPraiseLines.getOrElse(praiseIdx) { spec.studyPraiseLines.firstOrNull().orEmpty() }
        return CompanionVoiceLine(
            text = text,
            assetPath = spec.voiceAssetPath("study_praise", praiseIdx + 1),
            mood = if (praiseIdx == 1) CompanionMood.PROUD else CompanionMood.HAPPY,
        )
    }

    fun studyMilestoneVoiceLine(spec: CompanionMentorSpec, milestoneCount: Int): CompanionVoiceLine? {
        if (milestoneCount !in setOf(5, 10, 15, 20)) return null
        val text = when (spec.id) {
            "aurelia" -> when (milestoneCount) {
                5 -> "五枚词咒已点亮，不错的热身，继续随本皇前进吧！"
                10 -> "一口气记住十个单词，你的星穹之力正在觉醒呢！"
                15 -> "十五个词咒尽数收入囊中，离王者之境越来越近了！"
                else -> "二十个单词全部攻克！本皇亲自为你加冕今日的荣耀！"
            }
            "freya" -> when (milestoneCount) {
                5 -> "五个单词，节奏刚好开始，别停下。"
                10 -> "已经记住十个了，你的专注力值得认可。"
                15 -> "十五个单词稳稳拿下，保持这份冷静。"
                else -> "二十个词全部牢记，完美的执行力，干得漂亮。"
            }
            "lunaria" -> when (milestoneCount) {
                5 -> "星光点亮了五枚词咒，今晚的起步真温柔呢。"
                10 -> "已经记住十个单词啦，月影都在为你轻轻起舞哦。"
                15 -> "十五颗词星连成银弧了，真让人惊叹呢。"
                else -> "二十个单词圆满铭记，今夜的星图因你而格外璀璨！"
            }
            "serena" -> when (milestoneCount) {
                5 -> "连斩五词，剑势渐起，继续冲锋！"
                10 -> "十个单词干净利落拿下，好身手！"
                15 -> "十五连胜！你的锋芒已经无人可挡了！"
                else -> "二十个词咒全数攻破，这场试炼你赢得漂亮！"
            }
            "yukino" -> when (milestoneCount) {
                5 -> "才记住五个而已，哼，勉强算你进入状态了吧。"
                10 -> "居、居然一口气记住十个了？还算有点本事嘛。"
                15 -> "十五个单词都拿下了……好啦，本小姐承认你很厉害！"
                else -> "二十个全记住了？！不愧是本小姐亲自监督的人，太棒了！"
            }
            "kaede" -> when (milestoneCount) {
                5 -> "哇，记住五个单词啦！小狐狸给你摇摇尾巴加油哦！"
                10 -> "十个单词达成！你今天简直像开了魔法加速一样厉害呀！"
                15 -> "十五个啦十五个啦！再加把劲就要冲上顶峰咯！"
                else -> "二十个单词全部记住啦！太神啦，小狐狸要为你放烟花庆祝！"
            }
            "qingyi" -> when (milestoneCount) {
                5 -> "五词入心，如清风拂面，渐入佳境。"
                10 -> "十词已熟记，字字清朗，颇见功底呢。"
                15 -> "十五词连珠成玉，这份定力实属难得。"
                else -> "二十词圆满通达，今日修行功德圆满，可喜可贺。"
            }
            "vivian" -> when (milestoneCount) {
                5 -> "嗯哼，已经记住五个了呢，姐姐开始期待你的表现了哦。"
                10 -> "十个单词轻松拿下，小家伙比我想象的还要迷人嘛。"
                15 -> "十五个都记牢了呀，再这样优秀下去，姐姐可要奖励你了哦。"
                else -> "二十个单词全数征服，真是太出色了，今晚好好犒劳自己吧。"
            }
            "lina" -> when (milestoneCount) {
                5 -> "耶！前辈已经记住五个单词啦，势头超棒的！"
                10 -> "哇塞，一口气记住十个了！前辈今天状态拉满呀！"
                15 -> "十五个单词达成！前辈简直就是背词小天才嘛！"
                else -> "二十个单词全部搞定！前辈太强啦，给你一百个赞！"
            }
            "momona" -> when (milestoneCount) {
                5 -> "五词连击达成！舞台灯光已经为你亮起来啦！"
                10 -> "十个单词完美通关！全场节奏都被你掌控住咯！"
                15 -> "十五词超级安可！这波手感和爆发力简直无敌！"
                else -> "二十个单词大满贯！你就是今天最闪耀的词咒巨星！"
            }
            "claudie" -> when (milestoneCount) {
                5 -> "已经记住五个单词了呢，很稳健的开局，继续保持哦。"
                10 -> "十个单词都掌握得很扎实，这样的记忆效率非常棒。"
                15 -> "十五个单词稳步达成，你的专注度真的令人佩服呢。"
                else -> "二十个单词全部记牢啦，非常漂亮的一次深度学习！"
            }
            "deepia" -> when (milestoneCount) {
                5 -> "已记录五个单词。记忆曲线启动正常，继续保持输入速率。"
                10 -> "十个单词记忆达成。你的检索效率已超出基准线百分之二十。"
                15 -> "十五个单词稳态留存。距离本次最优峰值仅一步之遥。"
                else -> "二十个单词全部写入长期记忆模型。卓越的认知表现。"
            }
            "remi" -> when (milestoneCount) {
                5 -> "主人已经记住五个单词了呢，蕾米为您感到骄傲。"
                10 -> "十个单词全部记牢了，主人的智慧真是令蕾米敬佩。"
                15 -> "已经达成十五个单词啦，主人再稍微加把劲就圆满了呢。"
                else -> "二十个单词圆满达成！主人辛苦了，请允许蕾米为您献上掌声。"
            }
            else -> "已经连续记住${milestoneCount}个单词啦，继续加油！"
        }
        return CompanionVoiceLine(
            text = text,
            assetPath = spec.voiceAssetPath("milestone_$milestoneCount", 1),
            mood = if (milestoneCount >= 15) CompanionMood.PROUD else CompanionMood.HAPPY,
        )
    }

    fun burstShyVoiceLine(spec: CompanionMentorSpec): CompanionVoiceLine =
        CompanionVoiceLine(
            text = spec.burstShyLine,
            assetPath = spec.voiceAssetPath("burst_shy", 1),
            mood = CompanionMood.HURT,
        )

    fun classroomOvertimeVoiceLine(spec: CompanionMentorSpec): CompanionVoiceLine {
        val line = when (spec.id) {
            "aurelia" -> "下课铃响了又如何？趁手感正热，随本皇再多学一组吧！"
            "freya" -> "铃声只是短暂的休止。别松懈，继续下一组词咒训练。"
            "lunaria" -> "下课铃声真温柔呢……不过星光未眠，再陪我多记一组单词吧。"
            "serena" -> "下课铃响了，但剑意正盛，再来一组，一鼓作气拿下它！"
            "yukino" -> "哼，下课铃响了就想溜吗？本小姐还没听够呢，乖乖再背一组！"
            "kaede" -> "呀，下课铃响啦，再陪小狐狸多学一组嘛，就一组好不好？"
            "qingyi" -> "下课钟声悠扬，心境正清朗，不妨趁此时再多习一组佳词。"
            "vivian" -> "下课铃响了呀，这么快就想离开姐姐吗？再留下来多学一组嘛。"
            "lina" -> "叮铃铃下课啦！不过前辈状态超好耶，我们趁热打铁再来一组吧！"
            "momona" -> "下课铃响啦！安可时间到，快跟我一起再来一组词咒冲刺吧！"
            "claudie" -> "下课铃响了呢，这一组掌握得很扎实，要不要趁记忆清晰再学一组？"
            "deepia" -> "下课铃已触发。根据遗忘曲线，现在立刻追加一组，留存率最高。"
            "remi" -> "主人，下课铃响了呢，不过蕾米还想侍奉您再多学一组单词，可以吗？"
            else -> "下课铃响啦，趁手感正热，再继续多学一组吧！"
        }
        return CompanionVoiceLine(
            text = line,
            assetPath = spec.voiceAssetPath("classroom_overtime", 1),
            mood = CompanionMood.PROUD,
        )
    }

    fun shortWelcomeLine(spec: CompanionMentorSpec, state: EchoLociUiState): String =
        welcomeVoiceLine(spec, state).text

    fun resolveMoodAndLine(
        spec: CompanionMentorSpec,
        state: EchoLociUiState,
    ): Pair<CompanionMood, String> {
        val voice = welcomeVoiceLine(spec, state)
        return voice.mood to voice.text
    }
}
