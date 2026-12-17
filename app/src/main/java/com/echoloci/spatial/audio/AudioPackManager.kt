package com.echoloci.spatial.audio

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Target spoken language for pre-rendered `.elap` voice packs.
 */
enum class SpeechLang {
    EN,
    ZH,
}

/**
 * Metadata describing a pre-rendered voice pack bundled in assets or hot-plugged on disk.
 */
data class VoicePackInfo(
    val id: String,
    val lang: SpeechLang,
    val displayName: String,
    val accent: String,
    val engine: String,
    val packFile: String,
    val codec: String,
    val clipCount: Int,
    val isExternal: Boolean = false,
)

/**
 * Byte-range slice within a `.elap` binary bundle ready for [android.media.MediaExtractor].
 */
class PackClipSource(
    val fileDescriptor: FileDescriptor,
    val offset: Long,
    val length: Long,
    private val closeAction: () -> Unit,
) : Closeable {
    override fun close() {
        runCatching { closeAction() }
    }
}

/**
 * Byte span inside a `.elap` bundle.
 */
data class ClipSpan(
    val offset: Long,
    val length: Int,
)

/**
 * Pure-JVM index parser and binary-search lookup for `.elap` (EchoLoci Audio Pack) bundles.
 *
 * Binary header + sorted index layout (little-endian):
 * - Bytes 0..3: ASCII `"ELAP"`
 * - Bytes 4..7: `version` (uint32 = 1)
 * - Bytes 8..11: `entryCount` (uint32)
 * - Bytes 12..15: `flags` (uint32 = 0)
 * - Bytes 16..`16 + entryCount * 16`: sorted entries (`keyHash64: int64`, `offset: uint32`, `length: uint32`)
 */
class ElapIndex private constructor(
    private val hashes: LongArray,
    private val offsets: LongArray,
    private val lengths: IntArray,
) {
    val size: Int
        get() = hashes.size

    fun lookup(normalizedKey: String): ClipSpan? {
        if (hashes.isEmpty()) return null
        val target = hashKey(normalizedKey)
        val idx = Arrays.binarySearch(hashes, target)
        if (idx < 0) return null
        return ClipSpan(offset = offsets[idx], length = lengths[idx])
    }

    companion object {
        const val HEADER_SIZE = 16
        const val ENTRY_SIZE = 16
        private const val SUPPORTED_VERSION = 1

        /**
         * Reads the entry count from a 16-byte `.elap` header if valid, or `null` otherwise.
         */
        fun readEntryCount(headerBytes: ByteArray): Int? {
            if (headerBytes.size < HEADER_SIZE) return null
            if (headerBytes[0] != 'E'.code.toByte() ||
                headerBytes[1] != 'L'.code.toByte() ||
                headerBytes[2] != 'A'.code.toByte() ||
                headerBytes[3] != 'P'.code.toByte()
            ) {
                return null
            }
            val buf = ByteBuffer.wrap(headerBytes, 4, 12).order(ByteOrder.LITTLE_ENDIAN)
            val version = buf.int
            val entryCount = buf.int
            if (version != SUPPORTED_VERSION || entryCount < 0) return null
            return entryCount
        }

        /**
         * Parses header + sorted index bytes into an [ElapIndex], returning `null` if invalid or truncated.
         */
        fun parse(headerAndIndexBytes: ByteArray): ElapIndex? {
            val entryCount = readEntryCount(headerAndIndexBytes) ?: return null
            val requiredBytes = HEADER_SIZE.toLong() + entryCount.toLong() * ENTRY_SIZE.toLong()
            if (headerAndIndexBytes.size.toLong() < requiredBytes) return null

            val buf = ByteBuffer.wrap(headerAndIndexBytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(HEADER_SIZE)

            val hashes = LongArray(entryCount)
            val offsets = LongArray(entryCount)
            val lengths = IntArray(entryCount)
            for (i in 0 until entryCount) {
                hashes[i] = buf.long
                offsets[i] = buf.int.toLong() and 0xFFFFFFFFL
                val rawLen = buf.int.toLong() and 0xFFFFFFFFL
                if (rawLen <= 0L || rawLen > Int.MAX_VALUE.toLong()) return null
                lengths[i] = rawLen.toInt()
            }
            return ElapIndex(hashes = hashes, offsets = offsets, lengths = lengths)
        }

        /**
         * First 8 bytes of SHA-256(normalizedKey UTF-8) as big-endian signed 64-bit integer.
         */
        fun hashKey(normalizedKey: String): Long {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(normalizedKey.toByteArray(Charsets.UTF_8))
            return ByteBuffer.wrap(digest, 0, 8).order(ByteOrder.BIG_ENDIAN).long
        }
    }
}

/**
 * Manages bundled and hot-pluggable `.elap` voice packs and resolves zero-copy byte-range
 * clip descriptors for real-time spatial playback.
 */
class AudioPackManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val externalPacksDir = File(appContext.filesDir, EXTERNAL_PACKS_DIR)

    private val registryLock = Any()
    private val voicesById = LinkedHashMap<String, VoicePackInfo>()
    private val indexCache = ConcurrentHashMap<String, ElapIndex>()

    @Volatile
    private var defaultEnVoiceId: String = ""

    @Volatile
    private var defaultZhVoiceId: String = ""

    @Volatile
    private var selectedEnVoiceId: String = ""

    @Volatile
    private var selectedZhVoiceId: String = ""

    init {
        refreshCatalog()
    }

    /**
     * Rescans bundled `assets/audio/packs/` and hot-pluggable `filesDir/audio_packs/`.
     */
    fun refreshCatalog() {
        val discovered = LinkedHashMap<String, VoicePackInfo>()
        var manifestDefaultEn = ""
        var manifestDefaultZh = ""

        loadManifestFromAssets()?.let { parsed ->
            manifestDefaultEn = parsed.defaultEnVoiceId
            manifestDefaultZh = parsed.defaultZhVoiceId
            for (voice in parsed.voices) {
                if (assetPackExists(voice.packFile)) {
                    discovered[voice.id] = voice
                }
            }
        }

        if (externalPacksDir.exists() && externalPacksDir.isDirectory) {
            val extManifestFile = File(externalPacksDir, MANIFEST_FILE)
            if (extManifestFile.exists() && extManifestFile.isFile) {
                runCatching { extManifestFile.readText(Charsets.UTF_8) }.getOrNull()?.let { raw ->
                    parseManifestJson(raw, isExternal = true)?.let { parsed ->
                        if (parsed.defaultEnVoiceId.isNotBlank()) {
                            manifestDefaultEn = parsed.defaultEnVoiceId
                        }
                        if (parsed.defaultZhVoiceId.isNotBlank()) {
                            manifestDefaultZh = parsed.defaultZhVoiceId
                        }
                        for (voice in parsed.voices) {
                            val file = File(externalPacksDir, voice.packFile)
                            if (file.exists() && file.isFile) {
                                discovered[voice.id] = voice
                            }
                        }
                    }
                }
            }

            // Also auto-discover standalone *.elap files dropped directly into filesDir/audio_packs/
            val knownExternalFiles = discovered.values
                .filter { it.isExternal }
                .map { it.packFile }
                .toHashSet()
            externalPacksDir.listFiles { f -> f.isFile && f.name.endsWith(".elap") }
                .orEmpty()
                .sortedBy { it.name }
                .forEach { file ->
                    if (file.name !in knownExternalFiles) {
                        val id = file.name.removeSuffix(".elap")
                        val count = readExternalEntryCount(file)
                        if (count != null && count > 0) {
                            val inferredLang = if (id.startsWith("zh", ignoreCase = true)) {
                                SpeechLang.ZH
                            } else {
                                SpeechLang.EN
                            }
                            discovered[id] = VoicePackInfo(
                                id = id,
                                lang = inferredLang,
                                displayName = id,
                                accent = if (inferredLang == SpeechLang.ZH) "中文扩展包" else "英文扩展包",
                                engine = "elap",
                                packFile = file.name,
                                codec = "ogg_opus",
                                clipCount = count,
                                isExternal = true,
                            )
                        }
                    }
                }
        }

        synchronized(registryLock) {
            voicesById.clear()
            voicesById.putAll(discovered)
            indexCache.clear()
            defaultEnVoiceId = manifestDefaultEn
            defaultZhVoiceId = manifestDefaultZh
            selectedEnVoiceId = resolveVoiceIdLocked(selectedEnVoiceId, SpeechLang.EN)
            selectedZhVoiceId = resolveVoiceIdLocked(selectedZhVoiceId, SpeechLang.ZH)
        }
    }

    /**
     * Returns all discovered voice packs (bundled + hot-plugged external packs).
     */
    fun getAvailableVoices(): List<VoicePackInfo> = synchronized(registryLock) {
        voicesById.values.toList()
    }

    /**
     * Updates active English and Chinese voice pack IDs, falling back to defaults if unavailable.
     */
    fun setSelectedVoiceIds(enVoiceId: String, zhVoiceId: String) {
        synchronized(registryLock) {
            selectedEnVoiceId = resolveVoiceIdLocked(enVoiceId, SpeechLang.EN)
            selectedZhVoiceId = resolveVoiceIdLocked(zhVoiceId, SpeechLang.ZH)
        }
    }

    /**
     * Returns `true` if at least one non-empty pre-rendered pack is installed for both EN and ZH.
     */
    fun hasPacksForBothLanguages(): Boolean = synchronized(registryLock) {
        val hasEn = voicesById.values.any { it.lang == SpeechLang.EN && it.clipCount > 0 }
        val hasZh = voicesById.values.any { it.lang == SpeechLang.ZH && it.clipCount > 0 }
        hasEn && hasZh
    }

    /**
     * Returns `true` if any installed pack for [lang] contains [normalizedKey].
     */
    fun hasClip(normalizedKey: String, lang: SpeechLang): Boolean {
        val orderedPacks = synchronized(registryLock) {
            voicesById.values.filter { it.lang == lang && it.clipCount > 0 }
        }
        return orderedPacks.any { pack ->
            getOrLoadIndex(pack)?.lookup(normalizedKey) != null
        }
    }

    /**
     * Opens a seekable [PackClipSource] for [normalizedKey] in the selected [lang] voice pack
     * rotated by [voiceSlotOffset] (for HVPT dual-voice alternation), falling back to other
     * installed packs for [lang] if the target pack lacks the clip.
     */
    fun openClipSource(
        normalizedKey: String,
        lang: SpeechLang,
        voiceSlotOffset: Int = 0,
    ): PackClipSource? {
        val orderedPacks = synchronized(registryLock) {
            val preferredId = when (lang) {
                SpeechLang.EN -> selectedEnVoiceId
                SpeechLang.ZH -> selectedZhVoiceId
            }
            val matching = voicesById.values.filter { it.lang == lang && it.clipCount > 0 }
            resolvePackOrder(matching, preferredId, voiceSlotOffset)
        }
        if (orderedPacks.isEmpty()) return null

        for (pack in orderedPacks) {
            val index = getOrLoadIndex(pack) ?: continue
            val span = index.lookup(normalizedKey) ?: continue
            val opened = openSpanSource(pack, span)
            if (opened != null) return opened
        }
        return null
    }

    private fun resolveVoiceIdLocked(requestedId: String, lang: SpeechLang): String {
        val clean = requestedId.trim()
        val matching = voicesById.values.filter { it.lang == lang }
        if (matching.isEmpty()) return ""
        if (clean.isNotEmpty() && matching.any { it.id == clean }) {
            return clean
        }
        val manifestDefault = if (lang == SpeechLang.EN) defaultEnVoiceId else defaultZhVoiceId
        if (manifestDefault.isNotBlank() && matching.any { it.id == manifestDefault }) {
            return manifestDefault
        }
        return matching.first().id
    }

    private fun getOrLoadIndex(pack: VoicePackInfo): ElapIndex? {
        indexCache[pack.id]?.let { return it }
        val loaded = runCatching {
            if (pack.isExternal) {
                loadExternalIndex(File(externalPacksDir, pack.packFile))
            } else {
                loadAssetIndex(pack.packFile)
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed loading ELAP index for ${pack.id}", t)
        }.getOrNull() ?: return null

        indexCache[pack.id] = loaded
        return loaded
    }

    private fun loadAssetIndex(packFile: String): ElapIndex? {
        val assetPath = "$ASSETS_PACKS_DIR/$packFile"
        return appContext.assets.open(assetPath).use { input ->
            val header = ByteArray(ElapIndex.HEADER_SIZE)
            if (!readFully(input, header, 0, ElapIndex.HEADER_SIZE)) return null
            val entryCount = ElapIndex.readEntryCount(header) ?: return null
            val indexBytesLen = entryCount * ElapIndex.ENTRY_SIZE
            val combined = ByteArray(ElapIndex.HEADER_SIZE + indexBytesLen)
            System.arraycopy(header, 0, combined, 0, ElapIndex.HEADER_SIZE)
            if (indexBytesLen > 0 && !readFully(input, combined, ElapIndex.HEADER_SIZE, indexBytesLen)) {
                return null
            }
            ElapIndex.parse(combined)
        }
    }

    private fun loadExternalIndex(file: File): ElapIndex? {
        if (!file.exists() || !file.isFile) return null
        return FileInputStream(file).use { input ->
            val header = ByteArray(ElapIndex.HEADER_SIZE)
            if (!readFully(input, header, 0, ElapIndex.HEADER_SIZE)) return null
            val entryCount = ElapIndex.readEntryCount(header) ?: return null
            val indexBytesLen = entryCount * ElapIndex.ENTRY_SIZE
            val combined = ByteArray(ElapIndex.HEADER_SIZE + indexBytesLen)
            System.arraycopy(header, 0, combined, 0, ElapIndex.HEADER_SIZE)
            if (indexBytesLen > 0 && !readFully(input, combined, ElapIndex.HEADER_SIZE, indexBytesLen)) {
                return null
            }
            ElapIndex.parse(combined)
        }
    }

    private fun readExternalEntryCount(file: File): Int? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < ElapIndex.HEADER_SIZE) return@use null
                val header = ByteArray(ElapIndex.HEADER_SIZE)
                raf.readFully(header)
                ElapIndex.readEntryCount(header)
            }
        }.getOrNull()
    }

    private fun openSpanSource(pack: VoicePackInfo, span: ClipSpan): PackClipSource? {
        return runCatching {
            if (pack.isExternal) {
                val file = File(externalPacksDir, pack.packFile)
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                PackClipSource(
                    fileDescriptor = pfd.fileDescriptor,
                    offset = span.offset,
                    length = span.length.toLong(),
                    closeAction = { runCatching { pfd.close() } },
                )
            } else {
                val afd = appContext.assets.openFd("$ASSETS_PACKS_DIR/${pack.packFile}")
                PackClipSource(
                    fileDescriptor = afd.fileDescriptor,
                    offset = afd.startOffset + span.offset,
                    length = span.length.toLong(),
                    closeAction = { runCatching { afd.close() } },
                )
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed opening ELAP clip span for ${pack.id}", t)
        }.getOrNull()
    }

    private fun assetPackExists(packFile: String): Boolean {
        return runCatching {
            appContext.assets.openFd("$ASSETS_PACKS_DIR/$packFile").use { true }
        }.getOrDefault(false)
    }

    private data class ParsedManifest(
        val defaultEnVoiceId: String,
        val defaultZhVoiceId: String,
        val voices: List<VoicePackInfo>,
    )

    private fun loadManifestFromAssets(): ParsedManifest? {
        val raw = runCatching {
            appContext.assets.open("$ASSETS_PACKS_DIR/$MANIFEST_FILE")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }.getOrNull() ?: return null
        return parseManifestJson(raw, isExternal = false)
    }

    private fun parseManifestJson(raw: String, isExternal: Boolean): ParsedManifest? {
        if (raw.isBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val defaultEn = root.optString("defaultEnVoiceId", "").trim()
            val defaultZh = root.optString("defaultZhVoiceId", "").trim()
            val array = root.optJSONArray("voices")
            val list = ArrayList<VoicePackInfo>(array?.length() ?: 0)
            if (array != null) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val packFile = obj.optString("packFile", "").trim()
                    if (id.isEmpty() || packFile.isEmpty()) continue
                    val langStr = obj.optString("lang", "EN").trim().uppercase(Locale.ROOT)
                    val lang = if (langStr == "ZH") SpeechLang.ZH else SpeechLang.EN
                    list.add(
                        VoicePackInfo(
                            id = id,
                            lang = lang,
                            displayName = obj.optString("displayName", id).ifBlank { id },
                            accent = obj.optString("accent", ""),
                            engine = obj.optString("engine", "elap"),
                            packFile = packFile,
                            codec = obj.optString("codec", "ogg_opus"),
                            clipCount = obj.optInt("clipCount", 0),
                            isExternal = isExternal,
                        )
                    )
                }
            }
            ParsedManifest(defaultEn, defaultZh, list)
        }.getOrNull()
    }

    private fun readFully(
        input: java.io.InputStream,
        dest: ByteArray,
        offset: Int,
        length: Int,
    ): Boolean {
        var total = 0
        while (total < length) {
            val read = input.read(dest, offset + total, length - total)
            if (read <= 0) return false
            total += read
        }
        return true
    }

    companion object {
        private const val TAG = "AudioPackManager"
        private const val ASSETS_PACKS_DIR = "audio/packs"
        private const val EXTERNAL_PACKS_DIR = "audio_packs"
        private const val MANIFEST_FILE = "voices_manifest.json"

        /**
         * Orders [packs] starting from [preferredId] and rotates by [slotOffset] for HVPT alternation.
         */
        fun resolvePackOrder(
            packs: List<VoicePackInfo>,
            preferredId: String,
            slotOffset: Int = 0,
        ): List<VoicePackInfo> {
            if (packs.size <= 1) return packs
            val preferred = packs.firstOrNull { it.id == preferredId }
            val base = if (preferred != null) {
                listOf(preferred) + packs.filter { it.id != preferred.id }
            } else {
                packs
            }
            val shift = Math.floorMod(slotOffset, base.size)
            if (shift == 0) return base
            return base.drop(shift) + base.take(shift)
        }

        /**
         * Normalized lookup key for an English vocabulary word.
         */
        fun wordKey(word: String): String = "w:" + word.trim().lowercase(Locale.ROOT)

        /**
         * Normalized lookup key for an English example sentence.
         */
        fun exampleKey(example: String): String = "e:" + example.trim()

        /**
         * Normalized lookup key for a Chinese meaning/prompt.
         */
        fun zhKey(text: String): String = "z:" + text.replace("；", "，").trim()
    }
}
