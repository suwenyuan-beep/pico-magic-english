package com.echoloci.spatial.data

import android.content.Context
import android.util.Log
import com.echoloci.spatial.model.CocoObjectMapping
import com.echoloci.spatial.model.Language
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.WordPackMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Aggregated result of loading all vocabulary books and COCO-80 object mappings.
 */
data class LoadedVocabData(
    val books: List<WordPackMeta>,
    val wordsByBook: Map<String, List<WordEntry>>,
    val allWordsById: Map<String, WordEntry>,
    val cocoObjects: List<CocoObjectMapping>
)

/**
 * Loads bundled wordpack JSON files and COCO-80 bilingual mappings from `assets/wordpacks/` on [Dispatchers.IO].
 * Falls back gracefully to built-in seed entries if an asset file is absent or malformed.
 */
class VocabRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * Loads lightweight metadata for all vocabulary books from `wordpacks/manifest.json`
     * in `< 5 ms` without parsing tens of thousands of word entries at startup.
     */
    suspend fun loadBookMetas(): List<WordPackMeta> = withContext(Dispatchers.IO) {
        val raw = readAssetTextOrNull("wordpacks/$MANIFEST_FILE_NAME")
        if (raw.isNullOrBlank()) {
            return@withContext DEFAULT_BOOK_SPECS
        }
        try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("books") ?: return@withContext DEFAULT_BOOK_SPECS
            val parsed = ArrayList<WordPackMeta>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("bookId").trim()
                val fallback = DEFAULT_BOOK_SPECS.firstOrNull { it.bookId == id }
                    ?: DEFAULT_BOOK_SPECS.getOrNull(i)
                    ?: continue
                parsed.add(parseMeta(obj, fallback))
            }
            if (parsed.isEmpty()) DEFAULT_BOOK_SPECS else parsed
        } catch (t: Throwable) {
            Log.w(TAG, "Failed parsing manifest.json; using defaults.", t)
            DEFAULT_BOOK_SPECS
        }
    }

    /**
     * Loads all configured vocabulary books and COCO-80 object mappings.
     */
    suspend fun loadAll(): LoadedVocabData = withContext(Dispatchers.IO) {
        val specs = loadBookMetas()
        val books = ArrayList<WordPackMeta>(specs.size)
        val wordsByBook = LinkedHashMap<String, List<WordEntry>>(specs.size)
        val allWordsById = LinkedHashMap<String, WordEntry>()

        for (defaultSpec in specs) {
            val (meta, words) = loadBookInternal(defaultSpec)
            books.add(meta)
            wordsByBook[meta.bookId] = words
            for (entry in words) {
                allWordsById[entry.id] = entry
            }
        }

        val cocoObjects = loadCocoObjectsInternal()
        LoadedVocabData(
            books = books,
            wordsByBook = wordsByBook,
            allWordsById = allWordsById,
            cocoObjects = cocoObjects
        )
    }

    /**
     * Loads a single wordpack JSON asset, returning its resolved metadata and word list.
     */
    suspend fun loadBook(defaultSpec: WordPackMeta): Pair<WordPackMeta, List<WordEntry>> =
        withContext(Dispatchers.IO) {
            loadBookInternal(defaultSpec)
        }

    /**
     * Loads the COCO-80 bilingual spatial object vocabulary table.
     */
    suspend fun loadCocoObjects(): List<CocoObjectMapping> = withContext(Dispatchers.IO) {
        loadCocoObjectsInternal()
    }

    private fun loadBookInternal(defaultSpec: WordPackMeta): Pair<WordPackMeta, List<WordEntry>> {
        val assetPath = "wordpacks/${defaultSpec.fileName}"
        val rawText = readAssetTextOrNull(assetPath)
        if (rawText.isNullOrBlank()) {
            Log.w(TAG, "Wordpack asset missing ($assetPath); using built-in seed fallback.")
            return defaultSpec to seedWordsForBook(defaultSpec)
        }

        return try {
            val trimmed = rawText.trim()
            val meta: WordPackMeta
            val wordsArray: JSONArray?

            if (trimmed.startsWith("[")) {
                meta = defaultSpec
                wordsArray = JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                val metaObj = root.optJSONObject("meta")
                    ?: root.optJSONObject("bookMeta")
                    ?: root
                meta = parseMeta(metaObj, defaultSpec)
                wordsArray = root.optJSONArray("words")
                    ?: root.optJSONArray("entries")
                    ?: root.optJSONArray("items")
            }

            val parsedWords = parseWords(wordsArray, meta)
            if (parsedWords.isEmpty()) {
                Log.w(TAG, "Wordpack $assetPath contained 0 valid words; using built-in seed fallback.")
                val seeds = seedWordsForBook(meta)
                meta.copy(totalWords = seeds.size) to seeds
            } else {
                meta.copy(totalWords = parsedWords.size) to parsedWords
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to parse $assetPath; falling back to built-in seed words.", t)
            defaultSpec to seedWordsForBook(defaultSpec)
        }
    }

    private fun parseMeta(obj: JSONObject, fallback: WordPackMeta): WordPackMeta {
        val langStr = obj.optString("language", fallback.language.name)
        val language = parseLanguage(langStr, fallback.language)
        val totalUnits = obj.optInt("totalUnits", fallback.totalUnits).coerceAtLeast(1)
        val wordsPerUnit = obj.optInt("wordsPerUnit", fallback.wordsPerUnit).coerceAtLeast(1)
        val totalWords = obj.optInt("totalWords", fallback.totalWords.coerceAtLeast(totalUnits * wordsPerUnit))
            .coerceAtLeast(1)
        return WordPackMeta(
            bookId = obj.optString("bookId").ifBlank { fallback.bookId },
            language = language,
            title = obj.optString("title").ifBlank { fallback.title },
            subtitle = obj.optString("subtitle").ifBlank { fallback.subtitle },
            accentHex = obj.optString("accentHex").ifBlank { fallback.accentHex },
            totalUnits = totalUnits,
            wordsPerUnit = wordsPerUnit,
            fileName = obj.optString("fileName").ifBlank { fallback.fileName },
            totalWords = totalWords,
        )
    }

    private fun parseWords(array: JSONArray?, meta: WordPackMeta): List<WordEntry> {
        if (array == null || array.length() == 0) return emptyList()
        val perUnit = meta.wordsPerUnit.coerceAtLeast(1)
        val result = ArrayList<WordEntry>(array.length())

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val wordText = obj.optString("word").trim()
            if (wordText.isEmpty()) continue

            val fallbackUnit = (i / perUnit) + 1
            val fallbackOrder = (i % perUnit) + 1
            val unit = obj.optInt("unit", obj.optInt("unitIndex", fallbackUnit)).coerceAtLeast(1)
            val orderInUnit = obj.optInt("orderInUnit", fallbackOrder).coerceAtLeast(1)
            val bookId = obj.optString("bookId").ifBlank { meta.bookId }
            val id = obj.optString("id")
                .ifBlank { obj.optString("wordId") }
                .ifBlank { "${bookId}_u${unit}_$orderInUnit" }
            val lang = parseLanguage(obj.optString("language", meta.language.name), meta.language)

            result.add(
                WordEntry(
                    id = id,
                    bookId = bookId,
                    language = lang,
                    unit = unit,
                    orderInUnit = orderInUnit,
                    word = wordText,
                    reading = obj.optString("reading"),
                    romajiOrSyllables = obj.optString("romajiOrSyllables"),
                    pitchPattern = parseIntList(obj.optJSONArray("pitchPattern")),
                    pitchType = obj.optString("pitchType"),
                    pos = obj.optString("pos"),
                    meaningZh = obj.optString("meaningZh"),
                    exampleForeign = obj.optString("exampleForeign"),
                    exampleZh = obj.optString("exampleZh"),
                    etymology = obj.optString("etymology"),
                    memoryCue = obj.optString("memoryCue"),
                    confusables = parseStringList(obj.optJSONArray("confusables")),
                    initialKeyWord = obj.optBoolean("initialKeyWord", false)
                )
            )
        }
        return result
    }

    private fun loadCocoObjectsInternal(): List<CocoObjectMapping> {
        val assetPath = "wordpacks/$COCO_FILE_NAME"
        val rawText = readAssetTextOrNull(assetPath)
        if (rawText.isNullOrBlank()) {
            Log.w(TAG, "COCO mapping asset missing ($assetPath); using built-in seed fallback.")
            return seedCocoObjects()
        }

        return try {
            val trimmed = rawText.trim()
            val array = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("objects")
                    ?: root.optJSONArray("items")
                    ?: root.optJSONArray("cocoObjects")
                    ?: root.optJSONArray("classes")
                    ?: root.optJSONArray("labels")
            }

            if (array == null || array.length() == 0) {
                seedCocoObjects()
            } else {
                val parsed = ArrayList<CocoObjectMapping>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val cocoLabel = obj.optString("cocoLabel").ifBlank { obj.optString("label") }.trim()
                    if (cocoLabel.isEmpty()) continue
                    parsed.add(
                        CocoObjectMapping(
                            classId = obj.optInt("classId", i),
                            cocoLabel = cocoLabel,
                            meaningZh = obj.optString("meaningZh"),
                            enWord = obj.optString("enWord").ifBlank { cocoLabel },
                            enIpa = obj.optString("enIpa"),
                            enExtensions = parseStringList(obj.optJSONArray("enExtensions")),
                            jpWord = obj.optString("jpWord"),
                            jpReading = obj.optString("jpReading"),
                            jpPitchPattern = parseIntList(obj.optJSONArray("jpPitchPattern")),
                            jpExtensions = parseStringList(obj.optJSONArray("jpExtensions")),
                            exampleEn = obj.optString("exampleEn"),
                            exampleJp = obj.optString("exampleJp")
                        )
                    )
                }
                if (parsed.isEmpty()) seedCocoObjects() else parsed
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to parse $assetPath; falling back to built-in COCO seeds.", t)
            seedCocoObjects()
        }
    }

    private fun readAssetTextOrNull(assetPath: String): String? {
        return try {
            appContext.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseLanguage(@Suppress("UNUSED_PARAMETER") raw: String, @Suppress("UNUSED_PARAMETER") fallback: Language): Language {
        return Language.EN
    }

    private fun parseIntList(array: JSONArray?): List<Int> {
        if (array == null || array.length() == 0) return emptyList()
        val list = ArrayList<Int>(array.length())
        for (i in 0 until array.length()) {
            list.add(array.optInt(i, 0))
        }
        return list
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null || array.length() == 0) return emptyList()
        val list = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val s = array.optString(i).trim()
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }

    private fun seedWordsForBook(meta: WordPackMeta): List<WordEntry> {
        return when (meta.bookId) {
            "en_cet4" -> listOf(
                seedEn(meta.bookId, 1, 1, "academic", "/ˌækəˈdemɪk/", "ac·a·dem·ic", "adj.", "学术的；学院的", "The library opens early during the academic term.", "学期期间图书馆会提前开放。", "Akademeia(古希腊学园) → 学术的", "书桌上方悬浮着一顶蓝色学位帽", listOf("academy", "scholarly"), true),
                seedEn(meta.bookId, 1, 2, "collaborate", "/kəˈlæbəreɪt/", "col·lab·o·rate", "vi.", "合作；协作", "Researchers collaborate across continents on climate models.", "研究人员跨洲合作研究气候模型。", "col-(共同) + labor(劳动) → 共同劳动", "两盏暖光台灯并排亮起照亮同一张图纸", listOf("cooperate", "coordinate"), true),
                seedEn(meta.bookId, 1, 3, "efficient", "/ɪˈfɪʃnt/", "ef·fi·cient", "adj.", "高效的；有能力的", "Solar panels offer an efficient way to power sensors.", "太阳能板为传感器提供了高效供电方式。", "ef-(出) + facere(做) → 做出成果的", "时钟指针以极简轨道飞快划过", listOf("effective", "productive"), false),
                seedEn(meta.bookId, 1, 4, "perspective", "/pəˈspektɪv/", "per·spec·tive", "n.", "视角；观点；透视法", "Stepping back offers a clearer perspective on the problem.", "退一步能让人更清晰地看清问题。", "per-(穿透) + specere(看) → 透过表象看本质", "透过走廊窗框望见无限延伸的几何透视线", listOf("viewpoint", "prospective"), true)
            )
            "en_kaoyan" -> listOf(
                seedEn(meta.bookId, 1, 1, "address", "/əˈdres/", "ad·dress", "vt.", "设法解决；处理；发表演说", "The opening chapter addresses a gap in earlier studies.", "开篇第一章着力解决以往研究的空白。", "ad-(向) + directus(笔直) → 直面问题并处理", "面前的讲台浮现出一枚精准对准靶心的金箭", listOf("tackle", "resolve"), true),
                seedEn(meta.bookId, 1, 2, "discipline", "/ˈdɪsəplɪn/", "dis·ci·pline", "n.", "学科；纪律；训练", "Spatial computing blends optics and cognitive discipline.", "空间计算融合了光学与认知学科。", "discipulus(门徒) → 门徒研习的学科", "书架上整齐排列着刻有不同学科徽章的玉石", listOf("domain", "restraint"), true),
                seedEn(meta.bookId, 1, 3, "subtle", "/ˈsʌtl/", "sub·tle", "adj.", "微妙的；细微的；精妙的", "There is a subtle shift in light before dawn.", "黎明前的光线有着微妙的变化。", "sub-(在…下) + tela(织网) → 织得极细密的", "窗纱上几乎不可察觉的晨光涟漪", listOf("nuanced", "delicate"), false),
                seedEn(meta.bookId, 1, 4, "plausible", "/ˈplɔːzəbl/", "plau·si·ble", "adj.", "看似合理的；貌似有理的", "The hypothesis sounded plausible until new data arrived.", "在新数据出现前这个假说看似很合理。", "plaudere(鼓掌) → 值得鼓掌赞同的", "茶几上放着一份写满推导公式却留有问号的便签", listOf("credible", "feasible"), true)
            )
            else -> listOf(
                seedEn(meta.bookId, 1, 1, "ephemeral", "/ɪˈfemərəl/", "e·phem·er·al", "adj.", "短暂的；转瞬即逝的", "Cherry blossoms are celebrated precisely because their beauty is ephemeral.", "樱花之所以令人珍视，正因为它的绚烂转瞬即逝。", "epi-(在…上) + hemera(一天) → 朝生暮死的", "窗台上一朵只绽放一天的琉璃樱花", listOf("eternal", "transient"), true),
                seedEn(meta.bookId, 1, 2, "ubiquitous", "/juːˈbɪkwɪtəs/", "u·biq·ui·tous", "adj.", "无所不在的；普遍存在的", "Wireless sensors have become ubiquitous across modern smart homes.", "无线传感器在现代智能家居中已经无所不在。", "ubique(到处) + -ous → 无处不在的", "房间四周悬浮着无数微光传感节点", listOf("scarce", "omnipresent"), true),
                seedEn(meta.bookId, 1, 3, "serendipity", "/ˌserənˈdɪpəti/", "ser·en·dip·i·ty", "n.", "意外发现珍宝的运气；机缘巧合", "Finding that dictionary in a quiet shop was pure serendipity.", "在安静书店偶遇那本词典纯粹是机缘巧合。", "源自锡兰古称 Serendip → 意外惊喜的发现力", "书架夹缝中忽然滑落一枚发着暖光的金钥匙", listOf("coincidence", "fortuity"), true),
                seedEn(meta.bookId, 1, 4, "resilient", "/rɪˈzɪliənt/", "re·sil·ient", "adj.", "有弹性的；坚韧的；能迅速恢复的", "Coastal ecosystems proved remarkably resilient after the storm.", "风暴过后海岸生态系统展现出了惊人的恢复力。", "re-(回) + salire(跳跃) → 弹回原状的", "桌面上的水晶弹簧压扁后立刻优雅弹回", listOf("fragile", "flexible"), true)
            )
        }
    }

    private fun seedEn(
        bookId: String,
        unit: Int,
        orderInUnit: Int,
        word: String,
        reading: String,
        syllables: String,
        pos: String,
        meaningZh: String,
        exampleForeign: String,
        exampleZh: String,
        etymology: String,
        memoryCue: String,
        confusables: List<String>,
        initialKeyWord: Boolean
    ): WordEntry = WordEntry(
        id = "${bookId}_u${unit}_$orderInUnit",
        bookId = bookId,
        language = Language.EN,
        unit = unit,
        orderInUnit = orderInUnit,
        word = word,
        reading = reading,
        romajiOrSyllables = syllables,
        pitchPattern = emptyList(),
        pitchType = "",
        pos = pos,
        meaningZh = meaningZh,
        exampleForeign = exampleForeign,
        exampleZh = exampleZh,
        etymology = etymology,
        memoryCue = memoryCue,
        confusables = confusables,
        initialKeyWord = initialKeyWord
    )

    private fun seedCocoObjects(): List<CocoObjectMapping> = listOf(
        CocoObjectMapping(56, "chair", "椅子", "chair", "/tʃeər/", listOf("armchair", "swivel chair", "recliner"), "椅子", "いす", listOf(0, 1), listOf("肘掛け椅子", "座椅子"), "Please pull a chair up to the sunlit desk.", "日当たりのよい机に椅子を引き寄せた。"),
        CocoObjectMapping(41, "cup", "杯子；茶杯", "cup", "/kʌp/", listOf("mug", "teacup", "tumbler"), "コップ", "こっぷ", listOf(0, 1, 1), listOf("湯呑み", "マグカップ"), "A warm cup of tea sits beside the open book.", "開いた本の横に温かいお茶のコップがある。"),
        CocoObjectMapping(63, "laptop", "笔记本电脑", "laptop", "/ˈlæptɒp/", listOf("notebook", "trackpad", "ultrabook"), "ノートパソコン", "のーとぱそこん", listOf(0, 1, 1, 1, 1, 0, 0), listOf("キーボード", "画面"), "She opened her laptop to review the spatial notes.", "彼女は空間ノートを見直すためにノートパソコンを開いた。"),
        CocoObjectMapping(73, "book", "书本；典籍", "book", "/bʊk/", listOf("paperback", "hardcover", "volume"), "本", "ほん", listOf(1, 0), listOf("辞書", "文庫本"), "An illustrated book rests open on the oak table.", "挿絵入りの本がオークの机に開かれている。"),
        CocoObjectMapping(39, "bottle", "瓶子；水瓶", "bottle", "/ˈbɒtl/", listOf("thermos", "flask", "carafe"), "瓶", "びん", listOf(1, 0), listOf("水筒", "ペットボトル"), "Keep a glass bottle of water within easy reach.", "手の届くところにガラスの水瓶を置いておこう。"),
        CocoObjectMapping(66, "keyboard", "键盘", "keyboard", "/ˈkiːbɔːd/", listOf("mechanical keyboard", "keycap", "shortcut"), "キーボード", "きーぼーど", listOf(0, 1, 1, 0, 0), listOf("キー配列", "入力"), "The quiet mechanical keyboard feels crisp under each finger.", "静かなメカニカルキーボードは指先に心地よい。"),
        CocoObjectMapping(74, "clock", "时钟；挂钟", "clock", "/klɒk/", listOf("timepiece", "pendulum", "hourglass"), "時計", "とけい", listOf(0, 1, 1), listOf("掛け時計", "目覚まし時計"), "The wall clock chimes softly at the top of each hour.", "壁掛け時計が毎正時に優しく鳴る。"),
        CocoObjectMapping(58, "potted plant", "盆栽绿植", "potted plant", "/ˈpɒtɪd plɑːnt/", listOf("foliage", "botanical", "succulent"), "観葉植物", "かんようしょくぶつ", listOf(0, 1, 1, 1, 0, 0, 0, 0), listOf("鉢植え", "多肉植物"), "A potted plant adds calm greenery to the study corner.", "観葉植物が書斎の隅に穏やかな緑を添える。"),
        CocoObjectMapping(60, "dining table", "餐桌；木桌", "table", "/ˈteɪbl/", listOf("desk", "workbench", "surface"), "テーブル", "てーぶる", listOf(0, 1, 1, 1), listOf("机", "食卓"), "Words seem to float effortlessly above the wooden table.", "単語が木のテーブルの上に軽やかに浮かんでいる。"),
        CocoObjectMapping(67, "cell phone", "智能手机", "smartphone", "/ˈsmɑːtfəʊn/", listOf("handset", "mobile", "screen"), "スマートフォン", "すまーとふぉん", listOf(0, 1, 1, 1, 0, 0, 0), listOf("携帯電話", "通知"), "Place your phone face down for deeper focus.", "集中を深めるためにスマートフォンを伏せておこう。")
    )

    companion object {
        private const val TAG = "VocabRepository"
        private const val MANIFEST_FILE_NAME = "manifest.json"
        private const val COCO_FILE_NAME = "coco80_bilingual.json"

        val DEFAULT_BOOK_SPECS: List<WordPackMeta> = listOf(
            WordPackMeta(
                bookId = "en_cet4",
                language = Language.EN,
                title = "大学英语四级 · CET-4",
                subtitle = "高频核心词根与听力情景",
                accentHex = "#2B6CB0",
                totalUnits = 6,
                wordsPerUnit = 20,
                fileName = "en_cet4.json"
            ),
            WordPackMeta(
                bookId = "en_cet6",
                language = Language.EN,
                title = "大学英语六级 · CET-6",
                subtitle = "高阶学术与真题高频词汇",
                accentHex = "#C88A28",
                totalUnits = 6,
                wordsPerUnit = 20,
                fileName = "en_cet6.json"
            ),
            WordPackMeta(
                bookId = "en_kaoyan",
                language = Language.EN,
                title = "考研英语 · 核心5500精粹",
                subtitle = "长难句与熟词僻义突破",
                accentHex = "#5A67D8",
                totalUnits = 6,
                wordsPerUnit = 20,
                fileName = "en_kaoyan.json"
            )
        )
    }
}
