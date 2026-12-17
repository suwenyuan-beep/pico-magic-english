package com.echoloci.spatial.scene

import android.content.Context
import android.util.Log
import com.echoloci.spatial.game.EnemyArchetype
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordEntry
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import java.util.Locale

enum class AlphabetPropKind(
    val assetPath: String,
    val triggerWord: String,
    val labelZh: String,
    val effectZh: String,
) {
    BARREL("models/alphabet/prop_barrel.glb", "BOOM", "爆裂油桶", "炸飞周围敌兵"),
    HOURGLASS("models/alphabet/prop_hourglass.glb", "FREEZE", "时停沙漏", "全场减速 5 秒"),
    MEDKIT("models/alphabet/prop_medkit.glb", "HEAL", "急救医疗箱", "恢复 1 点生命"),
    EMP("models/alphabet/prop_emp.glb", "SHOCK", "电磁脉冲球", "全屏震晕清弹"),
    AMMO("models/alphabet/prop_ammo.glb", "POWER", "能量弹药箱", "接下来必定暴击"),
}

enum class AlphabetCoverKind(val assetPath: String) {
    CRATE("models/alphabet/cover_crate.glb"),
    BARRICADE("models/alphabet/cover_barricade.glb"),
}

/**
 * Pure-Kotlin metadata and initial-letter matching helpers for the 53-character Alphabet Universe.
 */
object AlphabetRosterMeta {
    private val LETTER_TITLES_ZH = mapOf(
        'a' to "宇航员",
        'b' to "棒球手",
        'c' to "牛仔",
        'd' to "侦探",
        'e' to "猫王",
        'f' to "四分卫",
        'g' to "街头黑帮",
        'h' to "嬉皮士",
        'i' to "钢铁侠",
        'j' to "王子",
        'k' to "国王",
        'l' to "救生员",
        'm' to "汽修工",
        'n' to "极客",
        'o' to "公路警",
        'p' to "朋克客",
        'q' to "女王",
        'r' to "说唱歌手",
        's' to "冲浪手",
        't' to "卡车司机",
        'u' to "山姆大叔",
        'v' to "魔术大亨",
        'w' to "摔角手",
        'x' to "黑衣特工",
        'y' to "复古主厨",
        'z' to "喜剧僵尸",
    )

    fun extractInitialLetter(word: String): Char {
        val lower = word.lowercase(Locale.ROOT)
        for (ch in lower) {
            if (ch in 'a'..'z') return ch
        }
        return 'a'
    }

    fun letterTitleZh(ch: Char): String =
        LETTER_TITLES_ZH[ch.lowercaseChar()] ?: "字母特工"

    fun uppercaseAssetPath(ch: Char): String {
        val c = if (ch.lowercaseChar() in 'a'..'z') ch.lowercaseChar() else 'a'
        return "models/alphabet/upper_$c.glb"
    }

    fun lowercaseAssetPath(ch: Char): String {
        val c = if (ch.lowercaseChar() in 'a'..'z') ch.lowercaseChar() else 'a'
        return "models/alphabet/lower_$c.glb"
    }

    /**
     * Picks the next unused word starting with [letter] from [deck] starting at [startCursor].
     * Returns `(wordEntry, nextCursor)` or `null` if no unused word matches [letter].
     */
    fun selectNextWordForLetter(
        letter: Char,
        deck: List<WordEntry>,
        usedWordIds: Set<String>,
        startCursor: Int,
    ): Pair<WordEntry, Int>? {
        if (deck.isEmpty()) return null
        val target = if (letter.lowercaseChar() in 'a'..'z') letter.lowercaseChar() else 'a'
        val size = deck.size
        val base = ((startCursor % size) + size) % size
        for (offset in 0 until size) {
            val idx = (base + offset) % size
            val entry = deck[idx]
            if (entry.id !in usedWordIds && extractInitialLetter(entry.word) == target) {
                return entry to ((idx + 1) % size)
            }
        }
        return null
    }
}

/**
 * Loads and clones Blender/Tripo `.glb` models from `assets/models/alphabet/` (with legacy fallback)
 * and manages multi-clip (`Idle`, `Attack`, `Hit`) skeletal animations across all 3 mini-games.
 */
class VoiceDefenseModelLibrary(private val context: Context) {

    data class InstantiatedModel(
        val entity: Entity,
        var animController: AnimationPlaybackController?,
        val idleLooped: AnimationResource?,
        val attackAnim: AnimationResource?,
        val hitAnim: AnimationResource?,
        val ownedResources: MutableList<Resource>,
        var playingOneShot: Boolean = false,
    ) {
        private var currentSpeed: Float = 1.0f

        fun ensureLoopPlaying() {
            if (!entity.valid) return
            val idle = idleLooped ?: return
            val ctrl = animController
            val needsRestart = ctrl == null || runCatching { ctrl.isComplete() || ctrl.isStopped() }.getOrDefault(true)
            if (needsRestart) {
                playingOneShot = false
                runCatching { ctrl?.close() }
                animController = if (idle.valid) {
                    runCatching {
                        entity.playAnimation(idle, AnimationPlayConfig()).also {
                            if (currentSpeed != 1.0f) it.setSpeed(currentSpeed)
                        }
                    }.getOrNull()
                } else {
                    null
                }
            }
        }

        fun playOneShot(clipName: String) {
            if (!entity.valid) return
            val target = when {
                clipName.equals("Attack", ignoreCase = true) -> attackAnim
                clipName.equals("Hit", ignoreCase = true) -> hitAnim
                else -> null
            } ?: return
            if (!target.valid) return
            runCatching { animController?.stop() }
            runCatching { animController?.close() }
            animController = runCatching {
                entity.playAnimation(target, AnimationPlayConfig()).also {
                    if (currentSpeed != 1.0f) it.setSpeed(currentSpeed)
                }
            }.getOrNull()
            playingOneShot = animController != null
        }

        fun setPlaybackSpeed(speed: Float) {
            val clamped = speed.coerceIn(0.15f, 2.5f)
            if (kotlin.math.abs(clamped - currentSpeed) < 0.02f) return
            currentSpeed = clamped
            runCatching {
                animController?.takeIf { it.valid }?.setSpeed(clamped)
            }
        }

        fun release() {
            runCatching { animController?.stop() }
            runCatching { animController?.close() }
            animController = null
            runCatching { idleLooped?.takeIf { it.valid }?.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (entity.valid) {
                    entity.removeFromParent()
                    entity.destroy(true)
                }
            }
        }
    }

    private val templateCache = HashMap<String, Entity>()

    fun preloadAll() {
        getOrLoadTemplate(MAGIC_DEFENSE_ARENA_PATH)
        getOrLoadTemplate(DEFENSE_ARENA_PATH)
        getOrLoadTemplate(DUEL_ARENA_PATH)
        for (cover in AlphabetCoverKind.entries) {
            getOrLoadTemplate(cover.assetPath)
        }
        for (prop in AlphabetPropKind.entries) {
            getOrLoadTemplate(prop.assetPath)
        }
        getOrLoadTemplate(HEART_ASSET_PATH)
    }

    fun instantiateAlphabetCharacter(letter: Char, uppercase: Boolean): InstantiatedModel {
        val path = if (uppercase) {
            AlphabetRosterMeta.uppercaseAssetPath(letter)
        } else {
            AlphabetRosterMeta.lowercaseAssetPath(letter)
        }
        return instantiateRiggedFromPath(path) ?: buildFallbackCharacter(uppercase)
    }

    fun instantiateAlphabetBoss(letter: Char): InstantiatedModel {
        val path = AlphabetRosterMeta.uppercaseAssetPath(letter)
        val model = instantiateRiggedFromPath(path, shouldShareMaterialInstance = false)
            ?: buildFallbackCharacter(uppercase = true)
        applyBossMaterialOverride(model.entity, model.ownedResources)
        return model
    }

    fun instantiateLowercaseBullet(letter: Char): InstantiatedModel {
        val path = AlphabetRosterMeta.lowercaseAssetPath(letter)
        return instantiateStaticFromPath(path) ?: buildFallbackCharacter(uppercase = false)
    }

    fun instantiateBossInfinity(): InstantiatedModel {
        return instantiateRiggedFromPath(BOSS_INFINITY_PATH) ?: buildFallbackCharacter(uppercase = true)
    }

    fun instantiateCover(kind: AlphabetCoverKind): InstantiatedModel {
        return instantiateStaticFromPath(kind.assetPath) ?: buildFallbackStaticBox(
            name = "fallback_cover_${kind.name}",
            size = Vector3(0.75f, 0.65f, 0.45f),
            color = Color4(0.18f, 0.28f, 0.42f, 1f),
        )
    }

    fun instantiateProp(kind: AlphabetPropKind): InstantiatedModel {
        return instantiateStaticFromPath(kind.assetPath) ?: buildFallbackStaticBox(
            name = "fallback_prop_${kind.name}",
            size = Vector3(0.32f, 0.36f, 0.32f),
            color = Color4(0.95f, 0.42f, 0.16f, 1f),
        )
    }

    fun instantiateDefenseArena(): InstantiatedModel {
        return instantiateStaticFromPath(MAGIC_DEFENSE_ARENA_PATH)
            ?: instantiateStaticFromPath(DEFENSE_ARENA_PATH)
            ?: instantiateStaticFromPath("$LEGACY_DIR/track_western_arena.glb")
            ?: InstantiatedModel(
                entity = Entity().apply { setName("defense_fallback_arena") },
                animController = null,
                idleLooped = null,
                attackAnim = null,
                hitAnim = null,
                ownedResources = ArrayList(),
            )
    }

    fun instantiateDuelArena(): InstantiatedModel {
        return instantiateStaticFromPath(DUEL_ARENA_PATH)
            ?: instantiateDefenseArena()
    }

    fun instantiateDuelFireEffect(): InstantiatedModel? {
        instantiateStaticFromPath(DUEL_FIRE_USDZ_PATH)?.let { return it }
        return runCatching {
            context.assets.open(DUEL_FIRE_USDZ_PATH).use { stream ->
                val loaded = Entity.load(stream, ModelFormat.USD)
                if (!loaded.valid) return null
                InstantiatedModel(
                    entity = loaded,
                    animController = null,
                    idleLooped = null,
                    attackAnim = null,
                    hitAnim = null,
                    ownedResources = ArrayList(),
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed loading official PICO fire USDZ: $DUEL_FIRE_USDZ_PATH", err)
        }.getOrNull()
    }

    fun instantiateEnemy(theme: VoiceDefenseTheme, archetype: EnemyArchetype): InstantiatedModel {
        val uppercase = archetype == EnemyArchetype.TROOPER || archetype == EnemyArchetype.HEAVY
        val fallbackChar = when (archetype) {
            EnemyArchetype.RUNNER -> 'c'
            EnemyArchetype.AERIAL -> 'p'
            EnemyArchetype.TROOPER -> 'a'
            EnemyArchetype.HEAVY -> 't'
        }
        return instantiateAlphabetCharacter(fallbackChar, uppercase)
    }

    fun instantiateArena(theme: VoiceDefenseTheme): InstantiatedModel = instantiateDefenseArena()

    fun instantiateHeartGem(): InstantiatedModel {
        instantiateStaticFromPath(HEART_ASSET_PATH)?.let { return it }
        val owned = ArrayList<Resource>()
        val mesh = MeshResource.createSphere(0.065f).also { owned.add(it) }
        val mat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.95f, 0.14f, 0.24f, 1f))
            setEmissiveColor(Color4(0.85f, 0.10f, 0.18f, 1f) * 0.35f)
            setRoughness(0.18f)
            setMetallic(0.15f)
        }.also { owned.add(it) }
        val gem = ModelEntity(mesh, mat).apply {
            setName("defense_fallback_heart")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.08f, 0f))
        }
        return InstantiatedModel(gem, null, null, null, null, owned)
    }

    fun releaseTemplates() {
        for (entity in templateCache.values) {
            runCatching {
                if (entity.valid) entity.destroy(true)
            }
        }
        templateCache.clear()
    }

    private fun instantiateStaticFromPath(path: String): InstantiatedModel? {
        val template = getOrLoadTemplate(path) ?: return null
        if (!template.valid) return null
        val cloned = runCatching {
            template.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull() ?: return null
        if (!cloned.valid) return null
        return InstantiatedModel(
            entity = cloned,
            animController = null,
            idleLooped = null,
            attackAnim = null,
            hitAnim = null,
            ownedResources = ArrayList(),
        )
    }

    private fun instantiateRiggedFromPath(
        path: String,
        shouldShareMaterialInstance: Boolean = true,
    ): InstantiatedModel? {
        val template = getOrLoadTemplate(path) ?: return null
        if (!template.valid) return null
        val cloned = runCatching {
            template.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = shouldShareMaterialInstance))
        }.getOrNull() ?: return null
        if (!cloned.valid) return null

        var idleLooped: AnimationResource? = null
        var attackAnim: AnimationResource? = null
        var hitAnim: AnimationResource? = null
        var ctrl: AnimationPlaybackController? = null

        runCatching {
            val anims = cloned.getAnimationResources()
            val idleRes = anims.firstOrNull { it.getName().equals("Idle", ignoreCase = true) } ?: anims.firstOrNull()
            attackAnim = anims.firstOrNull { it.getName().equals("Attack", ignoreCase = true) }
            hitAnim = anims.firstOrNull { it.getName().equals("Hit", ignoreCase = true) }
            if (idleRes != null && idleRes.valid) {
                idleLooped = idleRes.repeat(999)
                ctrl = cloned.playAnimation(idleLooped!!, AnimationPlayConfig())
            }
        }
        return InstantiatedModel(
            entity = cloned,
            animController = ctrl,
            idleLooped = idleLooped,
            attackAnim = attackAnim,
            hitAnim = hitAnim,
            ownedResources = ArrayList(),
        )
    }

    private fun applyBossMaterialOverride(
        root: Entity,
        ownedResources: MutableList<Resource>,
    ) {
        if (!root.valid) return
        val bossMat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(1.0f, 0.82f, 0.24f, 1f))
            setEmissiveColor(Color4(0.95f, 0.56f, 0.08f, 1f) * 0.52f)
            setMetallic(0.88f)
            setRoughness(0.18f)
        }.also { ownedResources.add(it) }

        val stack = ArrayDeque<Entity>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            if (!cur.valid) continue
            runCatching {
                val mc = cur.components.get<ModelComponent>()
                if (mc != null) {
                    val mats = mc.materials
                    for (i in 0 until mats.size) {
                        val existing = mats.get(i)
                        if (existing is PhysicallyBasedMaterial) {
                            // Preserve existing character textures while upgrading to royal-gold emissive metallic look
                            existing.setBaseColor(Color4(1.0f, 0.86f, 0.36f, 1f))
                            existing.setEmissiveColor(Color4(0.95f, 0.56f, 0.08f, 1f) * 0.42f)
                            existing.setMetallic(0.85f)
                            existing.setRoughness(0.20f)
                        } else {
                            mats.set(i, bossMat)
                        }
                    }
                }
            }
            for (child in cur.getChildren()) {
                stack.addLast(child)
            }
        }
    }

    private fun getOrLoadTemplate(assetPath: String): Entity? {
        templateCache[assetPath]?.let { cached ->
            if (cached.valid) return cached
        }
        return runCatching {
            val format = if (assetPath.endsWith(".usdz", ignoreCase = true) || assetPath.endsWith(".usd", ignoreCase = true)) {
                ModelFormat.USD
            } else {
                ModelFormat.GLTF
            }
            context.assets.open(assetPath).use { stream ->
                val loaded = Entity.load(stream, format)
                templateCache[assetPath] = loaded
                loaded
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed loading 3D asset: $assetPath", err)
        }.getOrNull()
    }

    private fun buildFallbackCharacter(uppercase: Boolean): InstantiatedModel {
        val owned = ArrayList<Resource>()
        val group = Entity().apply { setName("alphabet_fallback_${if (uppercase) "upper" else "lower"}") }
        val h = if (uppercase) 0.42f else 0.28f
        val mesh = MeshResource.createCylinder(if (uppercase) 0.14f else 0.10f, h).also { owned.add(it) }
        val mat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.24f, 0.72f, 0.96f, 1f))
            setRoughness(0.35f)
            setMetallic(0.15f)
        }.also { owned.add(it) }
        val body = ModelEntity(mesh, mat).apply {
            components.get<TransformComponent>()?.setPosition(Vector3(0f, h * 0.5f, 0f))
        }
        group.addChild(body)
        return InstantiatedModel(group, null, null, null, null, owned)
    }

    private fun buildFallbackStaticBox(name: String, size: Vector3, color: Color4): InstantiatedModel {
        val owned = ArrayList<Resource>()
        val mesh = MeshResource.createBox(size, 0f).also { owned.add(it) }
        val mat = PhysicallyBasedMaterial.create().apply {
            setBaseColor(color)
            setRoughness(0.4f)
            setMetallic(0.25f)
        }.also { owned.add(it) }
        val ent = ModelEntity(mesh, mat).apply {
            setName(name)
            components.get<TransformComponent>()?.setPosition(Vector3(0f, size.y * 0.5f, 0f))
        }
        return InstantiatedModel(ent, null, null, null, null, owned)
    }

    companion object {
        private const val TAG = "VoiceDefenseModelLib"
        private const val ALPHABET_DIR = "models/alphabet"
        private const val LEGACY_DIR = "models/defense"
        private const val MAGIC_DEFENSE_ARENA_PATH = "$ALPHABET_DIR/arena_magic_defense.glb"
        private const val DEFENSE_ARENA_PATH = "$ALPHABET_DIR/arena_defense_neon.glb"
        private const val DUEL_ARENA_PATH = "models/duel_wizard_arena.glb"
        private const val DUEL_FIRE_USDZ_PATH = "models/pico_official_fire.usdz"
        private const val BOSS_INFINITY_PATH = "$ALPHABET_DIR/boss_infinity.glb"
        private const val HEART_ASSET_PATH = "$LEGACY_DIR/prop_heart_gem.glb"
    }
}
