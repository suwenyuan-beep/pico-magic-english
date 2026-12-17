package com.echoloci.spatial.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.echoloci.spatial.game.DefenseEnemyState
import com.echoloci.spatial.game.DefenseLane
import com.echoloci.spatial.game.DuelCharacterPose
import com.echoloci.spatial.game.EnemyArchetype
import com.echoloci.spatial.game.VoiceDefenseEngine
import com.echoloci.spatial.game.stripChinesePosPrefix
import com.echoloci.spatial.model.VoiceDefenseTheme
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.model.firstChineseMeaning
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

/**
 * Procedural signboard, character wrapper, and tactical prop wrapper for Alphabet Defense & 1v1 Duel.
 *
 * Every character on the field represents the exact initial letter of its active word.
 * Defense mode uses [SignboardDisplayMode.ENGLISH_READ_ALOUD] (prominent English word + optional IPA/meaning);
 * 1v1 Duel uses [SignboardDisplayMode.CHINESE_RECALL_EN] (Chinese meaning + progressive letter-blank hints).
 */
object VoiceDefenseVisualFactory {

    enum class SignboardDisplayMode {
        ENGLISH_READ_ALOUD,
        CHINESE_RECALL_EN,
    }

    data class SignboardKey(
        val hintLevel: Int,
        val inDanger: Boolean,
        val theme: VoiceDefenseTheme,
        val wordId: String = "",
        val isBossStyle: Boolean = false,
        val hp: Int = 1,
        val maxHp: Int = 1,
        val displayMode: SignboardDisplayMode = SignboardDisplayMode.CHINESE_RECALL_EN,
    )

    class EnemyVisualHandle(
        val rootEntity: Entity,
        val modelScaleHolder: Entity,
        var modelInstance: VoiceDefenseModelLibrary.InstantiatedModel,
        val signboardEntity: ModelEntity,
        val signboardMat: UnlitMaterial,
        var signboardTex: TextureResource,
        val ownedResources: MutableList<Resource>,
        var lastSignboardKey: SignboardKey,
    ) {
        fun release() {
            modelInstance.release()
            runCatching { if (signboardTex.valid) signboardTex.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    class PropVisualHandle(
        val propId: Long,
        val kind: AlphabetPropKind,
        val rootEntity: Entity,
        val modelInstance: VoiceDefenseModelLibrary.InstantiatedModel,
        val signboardTex: TextureResource,
        val ownedResources: MutableList<Resource>,
    ) {
        fun release() {
            modelInstance.release()
            runCatching { if (signboardTex.valid) signboardTex.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    class WordMissileHandle(
        val rootEntity: Entity,
        val tex: TextureResource,
        val ownedResources: MutableList<Resource>,
    ) {
        fun release() {
            runCatching { if (tex.valid) tex.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    data class AgentBadgeKey(
        val letter: Char?,
        val isBoss: Boolean,
        val hp: Int,
        val maxHp: Int,
    )

    class AgentBadgeHandle(
        val rootEntity: Entity,
        val mat: UnlitMaterial,
        var tex: TextureResource,
        val ownedResources: MutableList<Resource>,
        var lastKey: AgentBadgeKey,
    ) {
        fun release() {
            runCatching { if (tex.valid) tex.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    class DefenseMageHandle(
        val lane: DefenseLane,
        val characterId: String,
        val displayNameZh: String,
        val rootEntity: Entity,
        val standee: DuelStandeeHandle?,
        val floorCircleEntity: Entity,
        val backHaloEntity: Entity,
        val ownedTextures: MutableList<TextureResource>,
        val ownedResources: MutableList<Resource>,
        var introElapsedSec: Float = 0f,
        var castAnimSec: Float = 0f,
        var hitAnimSec: Float = 0f,
        var tauntAnimSec: Float = 0f,
        var victoryLock: Boolean = false,
    ) {
        fun triggerIntro() {
            introElapsedSec = 0f
            tauntAnimSec = 1.15f
            victoryLock = false
            standee?.setPose(DuelCharacterPose.TAUNT)
        }

        fun triggerCast() {
            if (victoryLock) return
            castAnimSec = 0.68f
            standee?.setPose(DuelCharacterPose.ATTACK)
        }

        fun triggerHit() {
            if (victoryLock) return
            hitAnimSec = 0.56f
            castAnimSec = 0f
            tauntAnimSec = 0f
            standee?.setPose(DuelCharacterPose.HIT)
            standee?.setTint(Color4(1.0f, 0.72f, 0.78f, 1f))
        }

        fun triggerTaunt(durationSec: Float = 1.35f) {
            if (victoryLock) return
            tauntAnimSec = durationSec
            standee?.setPose(DuelCharacterPose.TAUNT)
        }

        fun triggerVictory() {
            victoryLock = true
            castAnimSec = 0f
            hitAnimSec = 0f
            standee?.setTint(Color4.WHITE)
            standee?.setPose(DuelCharacterPose.TAUNT)
        }

        fun update(dt: Float, elapsedSec: Float) {
            introElapsedSec += dt
            if (hitAnimSec > 0f) {
                hitAnimSec = (hitAnimSec - dt).coerceAtLeast(0f)
                if (hitAnimSec <= 0f) {
                    standee?.setTint(Color4.WHITE)
                }
            }
            if (castAnimSec > 0f) {
                castAnimSec = (castAnimSec - dt).coerceAtLeast(0f)
            }
            if (tauntAnimSec > 0f) {
                tauntAnimSec = (tauntAnimSec - dt).coerceAtLeast(0f)
            }

            val desiredPose = when {
                victoryLock -> DuelCharacterPose.TAUNT
                hitAnimSec > 0f -> DuelCharacterPose.HIT
                castAnimSec > 0f -> DuelCharacterPose.ATTACK
                tauntAnimSec > 0f -> DuelCharacterPose.TAUNT
                else -> DuelCharacterPose.IDLE
            }
            standee?.setPose(desiredPose)

            val introPop = if (introElapsedSec < 0.36f) {
                0.35f + 0.65f * (introElapsedSec / 0.36f)
            } else {
                1.0f
            }
            val lanePhase = lane.index * 1.35f
            val breathScale = 1.0f + 0.016f * kotlin.math.sin(elapsedSec * 2.2f + lanePhase)
            val actionScale = when {
                castAnimSec > 0f -> 1.07f
                hitAnimSec > 0f -> 1.04f
                tauntAnimSec > 0f || victoryLock -> 1.03f
                else -> 1.0f
            }
            val finalScale = 1.0f * introPop * breathScale * actionScale
            val shakeX = if (hitAnimSec > 0f) kotlin.math.sin(elapsedSec * 54f) * 0.055f else 0f
            val leanZ = when {
                castAnimSec > 0f -> 0.18f // Lean forward toward player (+Z in local arena frame)
                hitAnimSec > 0f -> -0.14f // Recoil backward
                else -> 0f
            }
            val standY = if (tauntAnimSec > 0f || victoryLock) {
                kotlin.math.abs(kotlin.math.sin(elapsedSec * 5.2f)) * 0.045f
            } else {
                0f
            }

            standee?.rootEntity?.takeIf { it.valid }?.components?.get<TransformComponent>()?.apply {
                setPosition(Vector3(shakeX, standY, leanZ))
                setScaleVector(Vector3(finalScale, finalScale, finalScale))
            }

            if (floorCircleEntity.valid) {
                val spinSpeed = if (castAnimSec > 0f) 48f else 13f
                val pulse = if (castAnimSec > 0f) 1.22f else 1.0f
                floorCircleEntity.components.get<TransformComponent>()?.apply {
                    setEulerAngles(EulerAngles(-90f, (elapsedSec * spinSpeed) % 360f, 0f))
                    setScaleVector(Vector3(pulse, pulse, 1f))
                }
            }
            if (backHaloEntity.valid) {
                val haloSpin = if (castAnimSec > 0f) -40f else -14f
                val haloScale = (if (castAnimSec > 0f) 1.18f else 1.0f) * introPop
                backHaloEntity.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3(shakeX, 1.08f + standY * 0.5f, -0.09f))
                    setEulerAngles(EulerAngles(0f, 0f, (elapsedSec * haloSpin) % 360f))
                    setScaleVector(Vector3(haloScale, haloScale, 1f))
                }
            }
        }

        fun release() {
            standee?.release()
            for (tex in ownedTextures) {
                runCatching { if (tex.valid) tex.close() }
            }
            ownedTextures.clear()
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    private const val SIGN_W_M = 0.94f
    private const val SIGN_H_M = 0.50f
    private const val TEX_W = 640
    private const val TEX_H = 352

    private const val DEFENSE_CARD_W_M = 0.84f
    private const val DEFENSE_CARD_H_M = 0.36f
    private const val DEFENSE_CARD_TEX_W = 576
    private const val DEFENSE_CARD_TEX_H = 248
    private const val DEFENSE_CARD_Y_OFFSET_M = -0.26f
    private const val DEFENSE_FAMILIAR_Y_OFFSET_M = 0.24f

    private const val PROP_SIGN_W_M = 0.72f
    private const val PROP_SIGN_H_M = 0.34f
    private const val PROP_TEX_W = 512
    private const val PROP_TEX_H = 240

    private const val MISSILE_W_M = 0.46f
    private const val MISSILE_H_M = 0.21f
    private const val MISSILE_TEX_W = 512
    private const val MISSILE_TEX_H = 224

    private const val AGENT_BADGE_W_M = 0.68f
    private const val AGENT_BADGE_H_M = 0.22f
    private const val AGENT_BADGE_TEX_W = 448
    private const val AGENT_BADGE_TEX_H = 144

    private const val DUEL_STANDEE_W_M = 1.29f
    private const val DUEL_STANDEE_H_M = 1.72f
    private const val DUEL_ORB_W_M = 0.56f
    private const val DUEL_ORB_H_M = 0.25f
    private const val DUEL_ORB_TEX_W = 512
    private const val DUEL_ORB_TEX_H = 228

    class DuelStandeeHandle(
        val rootEntity: Entity,
        private val normalEntities: Map<DuelCharacterPose, ModelEntity>,
        private val damagedEntities: Map<DuelCharacterPose, ModelEntity>,
        private val allMaterials: List<UnlitMaterial>,
        private val allTextures: List<TextureResource>,
        val ownedResources: MutableList<Resource>,
        private val hpBarEntity: ModelEntity? = null,
        private val hpBarMaterial: UnlitMaterial? = null,
        private val hpBarSampler: MaterialTextureSampler? = null,
    ) {
        var currentPose: DuelCharacterPose = DuelCharacterPose.IDLE
            private set
        var isDamaged: Boolean = false
            private set
        private var lastTint: Color4 = Color4.WHITE
        private var hpBarTexture: TextureResource? = null
        private var lastHpRenderKey: String = ""

        init {
            applyVisibleSprite()
        }

        fun updateOverheadHp(
            nameZh: String,
            hp: Int,
            maxHp: Int,
            isBoss: Boolean,
            isArmorBroken: Boolean,
        ) {
            // Overhead enemy HP bar replaced by giant right-side arena SAO HP panel
            hpBarEntity?.takeIf { it.valid }?.enabled = false
        }

        fun setPose(pose: DuelCharacterPose) {
            if (currentPose == pose) return
            currentPose = pose
            applyVisibleSprite()
        }

        fun setDamaged(damaged: Boolean) {
            if (isDamaged == damaged) return
            isDamaged = damaged
            applyVisibleSprite()
        }

        private fun applyVisibleSprite() {
            val target = if (currentPose == DuelCharacterPose.DEFEAT) {
                damagedEntities[DuelCharacterPose.DEFEAT]
                    ?: normalEntities[DuelCharacterPose.DEFEAT]
                    ?: damagedEntities[DuelCharacterPose.IDLE]
                    ?: normalEntities[DuelCharacterPose.IDLE]
                    ?: normalEntities.values.firstOrNull()
            } else if (isDamaged) {
                damagedEntities[currentPose]
                    ?: damagedEntities[DuelCharacterPose.IDLE]
                    ?: damagedEntities.values.firstOrNull()
                    ?: normalEntities[currentPose]
                    ?: normalEntities[DuelCharacterPose.IDLE]
                    ?: normalEntities.values.firstOrNull()
            } else {
                normalEntities[currentPose]
                    ?: normalEntities[DuelCharacterPose.IDLE]
                    ?: normalEntities.values.firstOrNull()
            }
            for (ent in normalEntities.values) {
                if (ent.valid) ent.enabled = (ent === target)
            }
            for (ent in damagedEntities.values) {
                if (ent.valid) ent.enabled = (ent === target)
            }
        }

        fun setTint(color: Color4) {
            if (color == lastTint) return
            lastTint = color
            for (mat in allMaterials) {
                if (mat.valid) {
                    mat.setBaseColor(color)
                }
            }
        }

        fun release() {
            hpBarTexture?.let { runCatching { if (it.valid) it.close() } }
            hpBarTexture = null
            for (tex in allTextures) {
                runCatching { if (tex.valid) tex.close() }
            }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    class DuelOrbVisualHandle(
        val orbId: Long,
        val rootEntity: Entity,
        private val plaqueRoot: Entity,
        private val mat: UnlitMaterial,
        private val sampler: MaterialTextureSampler,
        private var tex: TextureResource,
        private val ownedResources: MutableList<Resource>,
    ) {
        fun showChineseOrb(word: WordEntry, hintRevealed: Boolean) {
            val bmp = renderDuelOrbChineseBitmap(word, hintRevealed)
            swapTexture(bmp, "duel_orb_zh_${orbId}_${System.nanoTime()}")
        }

        fun showEnglishOrb(word: WordEntry, isPlayerStrike: Boolean, isCrit: Boolean) {
            val bmp = renderDuelOrbEnglishBitmap(word, isPlayerStrike, isCrit)
            swapTexture(bmp, "duel_orb_en_${orbId}_${System.nanoTime()}")
        }

        /**
         * Replaces the floating 2D word plaque with a large glowing crimson-gold 3D extruded English
         * word mesh that hurtles directly into the player during an enemy counter-attack.
         */
        fun transformTo3DAttackWord(
            textFactory: com.echoloci.spatial.text3d.SpatialText3DMeshFactory,
            word: WordEntry,
        ) {
            if (!rootEntity.valid) return
            if (plaqueRoot.valid) {
                plaqueRoot.enabled = false
            }
            val cleanText = word.word.trim().ifEmpty { "SPELL" }
            val baseScale = if (cleanText.length <= 7) {
                0.0022f
            } else {
                (0.0022f * (7f / cleanText.length)).coerceAtLeast(0.00125f)
            }
            val style = com.echoloci.spatial.text3d.Text3DStyle(
                textSizePx = 92f,
                depthMeters = 0.042f,
                scaleMeters = baseScale,
                faceColor = Color4(1.0f, 0.28f, 0.22f, 1f),
                faceEmissiveColor = Color4(1.0f, 0.30f, 0.18f, 1f),
                faceEmissiveIntensity = 0.28f,
                sideColor = Color4(0.28f, 0.08f, 0.05f, 1f),
                sideEmissiveIntensity = 0.0f,
                metallic = 0.58f,
                roughness = 0.22f,
                sideMetallic = 0.88f,
                sideRoughness = 0.30f,
            )
            val created = runCatching {
                textFactory.createWordEntity(
                    text = cleanText,
                    style = style,
                    interactable = false,
                )
            }.getOrNull() ?: return
            rootEntity.addChild(created.first)
        }

        private fun swapTexture(bmp: Bitmap, texName: String) {
            val newTex = createSignboardTexture(bmp, texName)
            bmp.recycle()
            val oldTex = tex
            if (mat.valid) {
                mat.setBaseColorTextureParameter(MaterialTextureParameter(newTex, sampler))
            }
            tex = newTex
            runCatching { if (oldTex.valid) oldTex.close() }
        }

        fun release() {
            runCatching { if (tex.valid) tex.close() }
            for (res in ownedResources) {
                runCatching { if (res.valid) res.close() }
            }
            ownedResources.clear()
            runCatching {
                if (rootEntity.valid) {
                    rootEntity.removeFromParent()
                    rootEntity.destroy(true)
                }
            }
        }
    }

    fun createDuelStandeeVisual(
        context: Context,
        characterId: String,
        isBoss: Boolean,
    ): DuelStandeeHandle? {
        val normalTextures = HashMap<DuelCharacterPose, TextureResource>(DuelCharacterPose.entries.size)
        val damagedTextures = HashMap<DuelCharacterPose, TextureResource>(DuelCharacterPose.entries.size)
        val allTextures = ArrayList<TextureResource>(DuelCharacterPose.entries.size * 2)

        fun loadAssetTexture(assetPath: String, texName: String): TextureResource? {
            val bmp = runCatching {
                context.assets.open(assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull() ?: return null
            val tex = createSignboardTexture(bmp, texName)
            bmp.recycle()
            allTextures.add(tex)
            return tex
        }

        for (pose in DuelCharacterPose.entries) {
            loadAssetTexture(
                assetPath = "duel_sprites/${characterId}_${pose.assetSuffix}.webp",
                texName = "duel_standee_${characterId}_${pose.assetSuffix}",
            )?.let { normalTextures[pose] = it }

            loadAssetTexture(
                assetPath = "duel_sprites/${characterId}_${pose.assetSuffix}_damaged.webp",
                texName = "duel_standee_${characterId}_${pose.assetSuffix}_damaged",
            )?.let { damagedTextures[pose] = it }
        }
        val idleTex = normalTextures[DuelCharacterPose.IDLE] ?: normalTextures.values.firstOrNull()
        if (idleTex == null) {
            for (t in allTextures) runCatching { if (t.valid) t.close() }
            return null
        }

        val owned = ArrayList<Resource>()
        val scaleMult = if (isBoss) 1.07f else 1.0f
        val quadW = DUEL_STANDEE_W_M * scaleMult
        val quadH = DUEL_STANDEE_H_M * scaleMult

        val mesh = createQuadMesh(quadW, quadH, "duel_standee_quad_$characterId").also {
            owned.add(it)
        }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }

        val root = Entity().apply { setName("duel_standee_root_$characterId") }
        val normalEntities = HashMap<DuelCharacterPose, ModelEntity>(normalTextures.size)
        val damagedEntities = HashMap<DuelCharacterPose, ModelEntity>(damagedTextures.size)
        val allMaterials = ArrayList<UnlitMaterial>(normalTextures.size + damagedTextures.size)

        fun createPoseEntity(tex: TextureResource, nameSuffix: String): ModelEntity {
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setApplyToneMapping(false)
            }.also {
                owned.add(it)
                allMaterials.add(it)
            }
            return ModelEntity(mesh, mat).apply {
                setName("duel_standee_${characterId}_$nameSuffix")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, quadH * 0.5f, 0f))
                enabled = false
                root.addChild(this)
            }
        }

        for ((pose, tex) in normalTextures) {
            normalEntities[pose] = createPoseEntity(tex, pose.assetSuffix)
        }
        for ((pose, tex) in damagedTextures) {
            damagedEntities[pose] = createPoseEntity(tex, "${pose.assetSuffix}_damaged")
        }

        // 3D Floating Overhead Opponent HP Bar right above the character's head
        val hpMesh = createQuadMesh(0.92f, 0.23f, "duel_hp_bar_quad_$characterId").also { owned.add(it) }
        val hpMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }
        val hpEntity = ModelEntity(hpMesh, hpMat).apply {
            setName("duel_standee_hp_bar_$characterId")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, quadH + 0.44f, 0.04f))
            enabled = false
            root.addChild(this)
        }

        return DuelStandeeHandle(
            rootEntity = root,
            normalEntities = normalEntities,
            damagedEntities = damagedEntities,
            allMaterials = allMaterials,
            allTextures = allTextures,
            ownedResources = owned,
            hpBarEntity = hpEntity,
            hpBarMaterial = hpMat,
            hpBarSampler = sampler,
        )
    }

    private fun renderDuelOverheadHpBitmap(
        nameZh: String,
        hp: Int,
        maxHp: Int,
        isBoss: Boolean,
        isArmorBroken: Boolean,
    ): Bitmap {
        val w = 512
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val frac = (hp.toFloat() / maxHp.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

        // Sleek dark obsidian pill card with glowing gold/crimson border
        val cardRect = RectF(10f, 10f, w - 10f, h - 10f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 16, 20, 34)
        }
        c.drawRoundRect(cardRect, 24f, 24f, bgPaint)

        val borderCol = when {
            isArmorBroken -> Color.argb(245, 244, 63, 94)
            isBoss -> Color.argb(245, 250, 204, 21)
            else -> Color.argb(225, 125, 211, 252)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            color = borderCol
        }
        c.drawRoundRect(cardRect, 24f, 24f, borderPaint)

        // Name + status tag on top row
        val prefix = if (isBoss) "👑 " else ""
        val statusTag = if (isArmorBroken) " · 💥破防" else ""
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 31f
            typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText("$prefix$nameZh$statusTag", 28f, 52f, namePaint)

        val hpText = "$hp / $maxHp"
        val hpNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isArmorBroken) Color.rgb(253, 164, 175) else Color.rgb(254, 240, 138)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.RIGHT
        }
        c.drawText(hpText, w - 28f, 52f, hpNumPaint)

        // HP bar track + vibrant gradient fill
        val barRect = RectF(28f, 70f, w - 28f, 102f)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 36, 42, 64)
        }
        c.drawRoundRect(barRect, 14f, 14f, trackPaint)

        if (frac > 0.005f) {
            val fillRight = barRect.left + (barRect.width() * frac).coerceAtLeast(24f)
            val fillRect = RectF(barRect.left, barRect.top, fillRight, barRect.bottom)
            val startCol = when {
                isArmorBroken -> Color.rgb(225, 29, 72)
                isBoss -> Color.rgb(234, 88, 12)
                else -> Color.rgb(16, 185, 129)
            }
            val endCol = when {
                isArmorBroken -> Color.rgb(251, 113, 133)
                isBoss -> Color.rgb(250, 204, 21)
                else -> Color.rgb(56, 189, 248)
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    fillRect.left, 0f, fillRect.right, 0f,
                    startCol, endCol, Shader.TileMode.CLAMP,
                )
            }
            c.drawRoundRect(fillRect, 14f, 14f, fillPaint)
            // Subtle glossy top highlight on HP fill
            val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(75, 255, 255, 255)
            }
            c.drawRoundRect(RectF(fillRect.left + 4f, fillRect.top + 3f, fillRect.right - 4f, fillRect.top + 11f), 6f, 6f, glossPaint)
        }
        return bmp
    }

    /**
     * Dedicated MR Anime Starlight Magic-Circle Arena for 词咒 1V1.
     * Replaces the legacy Alphabet 1v1 metal disc and military barricades with:
     * - Rotating glowing floor magic circle beneath the opponent standee
     * - Player-side luminous floor rune arc
     * - Counter-rotating celestial back halo behind the opponent
     * - 4 floating crystalline starlight pylons that bob gently and shift color per character/Boss
     */
    class AnimatedFlameCluster(
        val entity: Entity,
        val basePos: Vector3,
        val baseYawDeg: Float,
        val baseScaleX: Float,
        val baseScaleY: Float,
        val phase: Float,
        val speed: Float,
        val isCandle: Boolean,
    )

    class RisingFireSpark(
        val entity: Entity,
        val origin: Vector3,
        val phase: Float,
        val riseSpeed: Float,
        val swirlRadius: Float,
    )

    class DuelStarlightArenaHandle(
        val rootEntity: Entity,
        private val floorCircleEntity: Entity,
        private val backHaloEntity: Entity,
        private val flameClusters: List<AnimatedFlameCluster>,
        private val fireSparks: List<RisingFireSpark>,
        private val tintableMaterials: List<UnlitMaterial>,
        private val ownedResources: List<Resource>,
        private val ownedTextures: List<TextureResource>,
    ) {
        fun setThemeColor(accentColor: Color4, isBoss: Boolean) {
            val scale = if (isBoss) 1.12f else 1.0f
            backHaloEntity.takeIf { it.valid }
                ?.components?.get<TransformComponent>()
                ?.setScaleVector(Vector3(scale, scale, 1f))
            for (mat in tintableMaterials) {
                runCatching { mat.setBaseColor(accentColor) }
            }
        }

        fun animate(elapsedSec: Float) {
            if (!rootEntity.valid) return
            floorCircleEntity.takeIf { it.valid }
                ?.components?.get<TransformComponent>()
                ?.setEulerAngles(EulerAngles(-90f, (elapsedSec * 9.5f) % 360f, 0f))
            backHaloEntity.takeIf { it.valid }
                ?.components?.get<TransformComponent>()
                ?.setEulerAngles(EulerAngles(0f, 0f, -(elapsedSec * 14.0f) % 360f))

            // Real-time organic flickering & swaying fire for all 6 braziers + 12 floating candles
            for (fc in flameClusters) {
                if (!fc.entity.valid) continue
                val tc = fc.entity.components.get<TransformComponent>() ?: continue
                val t = elapsedSec * fc.speed + fc.phase
                val flickerH = 1.0f + 0.16f * kotlin.math.sin(t) + 0.09f * kotlin.math.sin(t * 2.37f + 0.7f) + 0.05f * kotlin.math.cos(t * 3.91f)
                val flickerW = 1.0f + 0.09f * kotlin.math.cos(t * 1.43f + 0.4f) - 0.05f * kotlin.math.sin(t * 2.81f)
                val swayZ = (if (fc.isCandle) 6.5f else 9.5f) * kotlin.math.sin(t * 0.85f + 1.1f)
                val sy = fc.baseScaleY * flickerH
                val sx = fc.baseScaleX * flickerW
                // Keep flame base anchored on the brazier/wick while height stretches upward
                val halfHeightLift = (sy - fc.baseScaleY) * (if (fc.isCandle) 0.055f else 0.21f)
                tc.setPosition(Vector3(fc.basePos.x, fc.basePos.y + halfHeightLift, fc.basePos.z))
                tc.setScaleVector(Vector3(sx, sy, 1f))
                tc.setEulerAngles(EulerAngles(0f, fc.baseYawDeg, swayZ))
            }

            // Continuously rising swirling glowing ember sparks above each brazier
            for (sp in fireSparks) {
                if (!sp.entity.valid) continue
                val tc = sp.entity.components.get<TransformComponent>() ?: continue
                val cycle = ((elapsedSec * sp.riseSpeed + sp.phase) % 1.0f + 1.0f) % 1.0f
                val riseY = cycle * 0.68f
                val swirlAngle = elapsedSec * 3.1f + sp.phase * 6.28f
                val dx = kotlin.math.cos(swirlAngle) * sp.swirlRadius * (0.4f + cycle)
                val dz = kotlin.math.sin(swirlAngle) * sp.swirlRadius * (0.4f + cycle)
                val scale = (kotlin.math.sin(cycle * Math.PI).toFloat()).coerceIn(0.05f, 1.0f)
                tc.setPosition(Vector3(sp.origin.x + dx, sp.origin.y + riseY, sp.origin.z + dz))
                tc.setScaleVector(Vector3(scale, scale, scale))
            }
        }

        fun release() {
            runCatching { if (rootEntity.valid) rootEntity.destroy(true) }
            for (t in ownedTextures) runCatching { if (t.valid) t.close() }
            for (r in ownedResources) runCatching { if (r.valid) r.close() }
        }
    }

    fun duelThemeColorForCharacter(characterId: String, isBoss: Boolean): Color4 {
        return when (characterId) {
            "lina" -> Color4(0.42f, 0.84f, 1.00f, 1f)
            "yukino" -> Color4(0.58f, 0.62f, 1.00f, 1f)
            "momona" -> Color4(1.00f, 0.45f, 0.80f, 1f)
            "claudie" -> Color4(1.00f, 0.66f, 0.36f, 1f)
            "vivian" -> Color4(1.00f, 0.34f, 0.56f, 1f)
            "serena" -> Color4(0.74f, 0.88f, 1.00f, 1f)
            "deepia" -> Color4(0.28f, 0.74f, 1.00f, 1f)
            "aurelia" -> Color4(1.00f, 0.82f, 0.28f, 1f)
            "kaede" -> Color4(1.00f, 0.48f, 0.54f, 1f)
            "remi" -> Color4(0.76f, 0.52f, 1.00f, 1f)
            "freya" -> Color4(0.45f, 0.90f, 1.00f, 1f)
            "qingyi" -> Color4(0.40f, 0.92f, 0.82f, 1f)
            "lunaria" -> Color4(0.78f, 0.60f, 1.00f, 1f)
            else -> if (isBoss) Color4(1.00f, 0.76f, 0.30f, 1f) else Color4(0.55f, 0.82f, 1.00f, 1f)
        }
    }

    fun createDuelStarlightArena(
        initialAccent: Color4 = Color4(0.55f, 0.82f, 1.00f, 1f),
        isBoss: Boolean = false,
    ): DuelStarlightArenaHandle {
        val owned = ArrayList<Resource>()
        val textures = ArrayList<TextureResource>()
        val tintable = ArrayList<UnlitMaterial>()

        val root = Entity().apply { setName("duel_starlight_arena_root") }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }

        // 1. High-res transparent glowing magic circle texture (white-gold base so setBaseColor tints cleanly)
        val circleBmp = renderDuelMagicCircleBitmap(isHalo = false)
        val circleTex = createSignboardTexture(circleBmp, "duel_arena_magic_circle").also { textures.add(it) }
        circleBmp.recycle()

        val haloBmp = renderDuelMagicCircleBitmap(isHalo = true)
        val haloTex = createSignboardTexture(haloBmp, "duel_arena_back_halo").also { textures.add(it) }
        haloBmp.recycle()

        val floorMesh = createQuadMesh(1.42f, 1.42f, "duel_floor_circle_quad").also { owned.add(it) }
        val floorMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(initialAccent)
            setBaseColorTextureParameter(MaterialTextureParameter(circleTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also {
            owned.add(it)
            tintable.add(it)
        }
        val floorCircle = ModelEntity(floorMesh, floorMat).apply {
            setName("duel_floor_magic_circle")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0.152f, -3.30f))
                setEulerAngles(EulerAngles(-90f, 0f, 0f))
            }
            root.addChild(this)
        }

        // Player-side luminous arcane magic circle inlaid on the near runway pad
        val playerMesh = createQuadMesh(1.26f, 1.26f, "duel_player_rune_quad").also { owned.add(it) }
        val playerMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(initialAccent.red, initialAccent.green, initialAccent.blue, 0.88f))
            setBaseColorTextureParameter(MaterialTextureParameter(circleTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also {
            owned.add(it)
            tintable.add(it)
        }
        ModelEntity(playerMesh, playerMat).apply {
            setName("duel_player_floor_rune")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0.152f, -0.28f))
                setEulerAngles(EulerAngles(-90f, 0f, 0f))
            }
            root.addChild(this)
        }

        // 2. Counter-rotating celestial back halo framing the Gothic pointed archway
        val haloMesh = createQuadMesh(2.26f, 2.26f, "duel_back_halo_quad").also { owned.add(it) }
        val haloMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(initialAccent)
            setBaseColorTextureParameter(MaterialTextureParameter(haloTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also {
            owned.add(it)
            tintable.add(it)
        }
        val backHalo = ModelEntity(haloMesh, haloMat).apply {
            setName("duel_standee_back_halo")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 1.62f, -3.84f))
                if (isBoss) setScaleVector(Vector3(1.10f, 1.10f, 1f))
            }
            root.addChild(this)
        }

        // Official PICO Spatial Editor GPU fire particles (pico_official_fire.usdz) are mounted by VoiceDefenseController
        return DuelStarlightArenaHandle(
            rootEntity = root,
            floorCircleEntity = floorCircle,
            backHaloEntity = backHalo,
            flameClusters = emptyList(),
            fireSparks = emptyList(),
            tintableMaterials = tintable,
            ownedResources = owned,
            ownedTextures = textures,
        )
    }

    private fun renderRealisticFlameBitmap(variant: Int): Bitmap {
        val w = 256
        val h = 320
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = w * 0.5f
        val lean = when (variant) {
            1 -> 18f
            2 -> -18f
            else -> 0f
        }

        // 1. Soft radial warm ambient fire halo
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, h * 0.66f, w * 0.46f,
                intArrayOf(
                    Color.argb(175, 255, 140, 20),
                    Color.argb(85, 255, 75, 10),
                    Color.argb(0, 255, 40, 0),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, h * 0.66f, w * 0.46f, glowPaint)

        fun drawTongue(baseX: Float, baseY: Float, tipX: Float, tipY: Float, halfW: Float, topCol: Int, botCol: Int) {
            val path = Path().apply {
                moveTo(baseX, baseY)
                cubicTo(baseX - halfW * 1.35f, baseY - (baseY - tipY) * 0.34f, tipX - halfW * 0.55f, tipY + (baseY - tipY) * 0.32f, tipX, tipY)
                cubicTo(tipX + halfW * 0.55f, tipY + (baseY - tipY) * 0.32f, baseX + halfW * 1.35f, baseY - (baseY - tipY) * 0.34f, baseX, baseY)
                close()
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(baseX, baseY, tipX, tipY, botCol, topCol, Shader.TileMode.CLAMP)
            }
            c.drawPath(path, p)
        }

        // 2. Outer fiery red-orange side licks & main tall tongue
        drawTongue(cx - 26f, h * 0.88f, cx - 58f + lean * 0.7f, h * 0.30f, 36f, Color.argb(0, 230, 50, 5), Color.argb(220, 255, 110, 12))
        drawTongue(cx + 26f, h * 0.88f, cx + 56f + lean * 0.7f, h * 0.34f, 34f, Color.argb(0, 230, 50, 5), Color.argb(220, 255, 110, 12))
        drawTongue(cx, h * 0.92f, cx + lean, h * 0.08f, 64f, Color.argb(15, 255, 80, 10), Color.argb(245, 255, 165, 25))

        // 3. Bright golden-amber mid flame
        drawTongue(cx, h * 0.90f, cx + lean * 0.65f, h * 0.24f, 44f, Color.argb(40, 255, 185, 30), Color.argb(250, 255, 230, 95))

        // 4. Incandescent white-yellow hot inner core
        drawTongue(cx, h * 0.88f, cx + lean * 0.35f, h * 0.44f, 26f, Color.argb(90, 255, 245, 175), Color.argb(255, 255, 255, 235))
        return bmp
    }

    private fun renderDuelMagicCircleBitmap(isHalo: Boolean): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = size * 0.5f
        val cy = size * 0.5f

        // Soft radial aura glow (white base so material tint colors it richly)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, size * 0.48f,
                intArrayOf(
                    Color.argb(if (isHalo) 65 else 95, 255, 255, 255),
                    Color.argb(if (isHalo) 35 else 55, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, cy, size * 0.48f, glowPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(235, 255, 255, 255)
        }
        // Concentric crisp arcane rings
        ringPaint.strokeWidth = if (isHalo) 5.5f else 7.5f
        c.drawCircle(cx, cy, size * 0.455f, ringPaint)
        ringPaint.strokeWidth = 3.0f
        ringPaint.color = Color.argb(195, 255, 255, 255)
        c.drawCircle(cx, cy, size * 0.422f, ringPaint)
        c.drawCircle(cx, cy, size * 0.315f, ringPaint)
        if (!isHalo) {
            ringPaint.strokeWidth = 2.5f
            c.drawCircle(cx, cy, size * 0.195f, ringPaint)
        }

        // 8-point starburst sacred geometry
        ringPaint.strokeWidth = 3.2f
        ringPaint.color = Color.argb(180, 255, 255, 255)
        val rStar = size * 0.422f
        for (i in 0 until 8) {
            val a1 = Math.toRadians(i * 45.0)
            val a2 = Math.toRadians(((i * 45) + 135) % 360 * 1.0)
            c.drawLine(
                cx + (rStar * kotlin.math.cos(a1)).toFloat(),
                cy + (rStar * kotlin.math.sin(a1)).toFloat(),
                cx + (rStar * kotlin.math.cos(a2)).toFloat(),
                cy + (rStar * kotlin.math.sin(a2)).toFloat(),
                ringPaint,
            )
        }

        // 24 outer celestial rune ticks & starlight dots
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(245, 255, 255, 255)
        }
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0)
            val cosA = kotlin.math.cos(a).toFloat()
            val sinA = kotlin.math.sin(a).toFloat()
            if (i % 3 == 0) {
                c.drawCircle(cx + size * 0.438f * cosA, cy + size * 0.438f * sinA, 5.5f, dotPaint)
            } else {
                ringPaint.strokeWidth = 2.6f
                c.drawLine(
                    cx + size * 0.425f * cosA, cy + size * 0.425f * sinA,
                    cx + size * 0.452f * cosA, cy + size * 0.452f * sinA,
                    ringPaint,
                )
            }
        }
        return bmp
    }

    fun createDuelOrbVisual(
        orbId: Long,
        word: WordEntry,
        hintRevealed: Boolean,
        showEnglishCard: Boolean = false,
    ): DuelOrbVisualHandle {
        val owned = ArrayList<Resource>()
        val bmp = if (showEnglishCard) {
            renderDuelOrbEnglishBitmap(word, isPlayerStrike = false, isCrit = false)
        } else {
            renderDuelOrbChineseBitmap(word, hintRevealed)
        }
        val thickPlaque = MagicWordPlaque3D.createThickPlaqueEntity(
            namePrefix = "duel_orb_$orbId",
            widthM = DUEL_ORB_W_M,
            heightM = DUEL_ORB_H_M,
            depthM = 0.018f,
            frontBitmap = bmp,
            gemAccent = if (hintRevealed) MagicWordPlaque3D.GemAccent.GOLD else MagicWordPlaque3D.GemAccent.SAPPHIRE,
            includeSlotRing = false,
            own = { owned.add(it) },
        )
        bmp.recycle()

        val root = Entity().apply { setName("duel_orb_root_$orbId") }
        root.addChild(thickPlaque.root)

        return DuelOrbVisualHandle(
            orbId = orbId,
            rootEntity = root,
            plaqueRoot = thickPlaque.root,
            mat = thickPlaque.frontMat,
            sampler = thickPlaque.sampler,
            tex = thickPlaque.frontTex,
            ownedResources = owned,
        )
    }

    /**
     * Renders a crisp Sword Art Online (SAO) inspired 2D spatial banner quad (`3`, `2`, `1`,
     * `DUEL!`, `K.O.!`, `DEFEAT`) with luminous translucent framing, corner brackets, and glowing text.
     */
    fun createSaoDuelBannerQuad(
        headline: String,
        subtitle: String,
        accentColorInt: Int,
        isNumeral: Boolean = false,
        widthM: Float = if (isNumeral) 0.72f else 1.28f,
        heightM: Float = if (isNumeral) 0.72f else 0.50f,
    ): Pair<Entity, List<Resource>> {
        val owned = ArrayList<Resource>(4)
        val bmpW = if (isNumeral) 640 else 1024
        val bmpH = if (isNumeral) 640 else 400
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = bmpW * 0.5f
        val cy = bmpH * 0.5f

        val r = (accentColorInt shr 16) and 0xFF
        val g = (accentColorInt shr 8) and 0xFF
        val b = accentColorInt and 0xFF
        val accentSoft = android.graphics.Color.argb(54, r, g, b)
        val accentMid = android.graphics.Color.argb(185, r, g, b)
        val accentGlow = android.graphics.Color.argb(240, r, g, b)

        if (isNumeral) {
            // SAO concentric diamond + circular tech reticle for 3 / 2 / 1
            val outerR = bmpW * 0.41f
            val innerR = bmpW * 0.34f
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = android.graphics.Color.argb(175, 8, 16, 36)
            }
            canvas.drawCircle(cx, cy, innerR, fillPaint)

            val glowRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 10f
                color = accentGlow
                setShadowLayer(22f, 0f, 0f, accentGlow)
            }
            canvas.drawCircle(cx, cy, innerR, glowRing)

            val diamondPath = android.graphics.Path().apply {
                moveTo(cx, cy - outerR)
                lineTo(cx + outerR, cy)
                lineTo(cx, cy + outerR)
                lineTo(cx - outerR, cy)
                close()
            }
            val diamondStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f
                color = accentMid
            }
            canvas.drawPath(diamondPath, diamondStroke)

            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 260f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                setShadowLayer(28f, 0f, 0f, accentGlow)
            }
            val fm = numPaint.fontMetrics
            canvas.drawText(headline, cx, cy - (fm.ascent + fm.descent) * 0.5f - 10f, numPaint)

            if (subtitle.isNotBlank()) {
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentGlow
                    textSize = 36f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                    letterSpacing = 0.22f
                }
                canvas.drawText(subtitle, cx, cy + innerR * 0.66f, subPaint)
            }
        } else {
            // SAO horizontal ribbon banner for DUEL! / K.O.! / DEFEAT
            val bandTop = bmpH * 0.14f
            val bandBottom = bmpH * 0.86f
            val bandRect = RectF(28f, bandTop, bmpW - 28f, bandBottom)
            val bgGrad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, bmpW.toFloat(), 0f,
                    intArrayOf(
                        android.graphics.Color.argb(15, 8, 16, 36),
                        android.graphics.Color.argb(215, 10, 18, 40),
                        android.graphics.Color.argb(215, 10, 18, 40),
                        android.graphics.Color.argb(15, 8, 16, 36),
                    ),
                    floatArrayOf(0f, 0.16f, 0.84f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRoundRect(bandRect, 22f, 22f, bgGrad)

            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentSoft
            }
            canvas.drawRoundRect(bandRect, 22f, 22f, tintPaint)

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6f
                color = accentGlow
                setShadowLayer(18f, 0f, 0f, accentGlow)
            }
            canvas.drawLine(64f, bandTop + 4f, bmpW - 64f, bandTop + 4f, linePaint)
            canvas.drawLine(64f, bandBottom - 4f, bmpW - 64f, bandBottom - 4f, linePaint)

            // Side diamond markers
            val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = accentGlow
            }
            for (mx in listOf(74f, bmpW - 74f)) {
                val p = android.graphics.Path().apply {
                    moveTo(mx, cy - 16f)
                    lineTo(mx + 16f, cy)
                    lineTo(mx, cy + 16f)
                    lineTo(mx - 16f, cy)
                    close()
                }
                canvas.drawPath(p, markerPaint)
            }

            val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = if (headline.length <= 5) 148f else 122f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.08f
                setShadowLayer(28f, 0f, 0f, accentGlow)
            }
            val fm = headPaint.fontMetrics
            val headY = if (subtitle.isNotBlank()) cy - 14f else cy - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(headline, cx, headY, headPaint)

            if (subtitle.isNotBlank()) {
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentGlow
                    textSize = 40f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                    letterSpacing = 0.14f
                    setShadowLayer(12f, 0f, 0f, android.graphics.Color.argb(180, 0, 0, 0))
                }
                canvas.drawText(subtitle, cx, bandBottom - 40f, subPaint)
            }
        }

        val tex = createSignboardTexture(bmp, "sao_banner_${System.nanoTime()}").also { owned.add(it) }
        bmp.recycle()
        val sampler = MaterialTextureSampler()
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setOpacity(1.0f)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }
        val mesh = MeshResource.createPlane(widthM, heightM).also { owned.add(it) }
        val ent = ModelEntity(mesh, mat).apply {
            setName("sao_duel_banner_${System.nanoTime()}")
            if (components.get<TransformComponent>() == null) {
                components.set(TransformComponent())
            }
        }
        return ent to owned
    }

    private fun renderDuelOrbChineseBitmap(word: WordEntry, hintRevealed: Boolean): Bitmap {
        val hintLabel = if (hintRevealed) {
            val cleanWord = word.word.trim()
            val firstChar = cleanWord.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
            val phonetic = word.reading.trim().ifEmpty { word.romajiOrSyllables.trim() }
            when {
                phonetic.isNotEmpty() && firstChar.isNotEmpty() -> "[$firstChar] $phonetic"
                phonetic.isNotEmpty() -> phonetic
                firstChar.isNotEmpty() -> "首字母 [$firstChar] · ${cleanWord.length} 字母"
                else -> "${cleanWord.length} 字母"
            }
        } else {
            ""
        }
        return MagicWordPlaque3D.renderP1PlaqueBitmap(
            englishWord = "",
            chineseMeaning = word.meaningZh.ifBlank { word.word },
            phoneticOrHint = hintLabel,
            gemAccent = if (hintRevealed) MagicWordPlaque3D.GemAccent.GOLD else MagicWordPlaque3D.GemAccent.SAPPHIRE,
            dangerHighlight = false,
            goldWordAccent = true,
            widthPx = DUEL_ORB_TEX_W,
            heightPx = DUEL_ORB_TEX_H,
        )
    }

    private fun renderDuelOrbEnglishBitmap(
        word: WordEntry,
        isPlayerStrike: Boolean,
        isCrit: Boolean,
    ): Bitmap {
        return MagicWordPlaque3D.renderP1PlaqueBitmap(
            englishWord = word.word.trim(),
            chineseMeaning = word.meaningZh,
            gemAccent = when {
                !isPlayerStrike -> MagicWordPlaque3D.GemAccent.RUBY
                isCrit -> MagicWordPlaque3D.GemAccent.GOLD
                else -> MagicWordPlaque3D.GemAccent.EMERALD
            },
            dangerHighlight = !isPlayerStrike,
            goldWordAccent = isPlayerStrike,
            widthPx = DUEL_ORB_TEX_W,
            heightPx = DUEL_ORB_TEX_H,
        )
    }

    fun createEnemyVisual(
        enemy: DefenseEnemyState,
        theme: VoiceDefenseTheme,
        modelLib: VoiceDefenseModelLibrary,
        forceUppercase: Boolean? = null,
        isBossStyle: Boolean = false,
        displayMode: SignboardDisplayMode = SignboardDisplayMode.CHINESE_RECALL_EN,
    ): EnemyVisualHandle {
        val owned = ArrayList<Resource>()
        val root = Entity().apply {
            setName("defense_enemy_${enemy.id}")
        }

        val effectiveBoss = isBossStyle
        val isEnglishCard = displayMode == SignboardDisplayMode.ENGLISH_READ_ALOUD
        val scaleVal = enemy.archetype.modelScale * (if (isBossStyle) 1.24f else 1.0f)
        val modelScaleHolder = Entity().apply {
            setName("defense_enemy_scale_${enemy.id}")
            components.get<TransformComponent>()?.apply {
                if (isEnglishCard) {
                    setPosition(Vector3(0f, DEFENSE_FAMILIAR_Y_OFFSET_M, 0f))
                }
                setScaleVector(Vector3(scaleVal, scaleVal, scaleVal))
            }
        }
        root.addChild(modelScaleHolder)

        val letter = AlphabetRosterMeta.extractInitialLetter(enemy.wordEntry.word)
        val uppercase = forceUppercase ?: (enemy.archetype == EnemyArchetype.TROOPER || enemy.archetype == EnemyArchetype.HEAVY)
        val modelInstance = modelLib.instantiateAlphabetCharacter(letter, uppercase)
        if (modelInstance.entity.valid) {
            modelScaleHolder.addChild(modelInstance.entity)
        }

        val collider = ShapeResource.createBox(Vector3(0.95f, 1.35f, 0.95f)).also { owned.add(it) }
        root.components.set(CollisionComponent(listOf(collider), PhysicsMaterialResource()))
        root.components.set(InteractableComponent())

        val key = SignboardKey(
            hintLevel = enemy.hintLevel,
            inDanger = enemy.inDangerZone,
            theme = theme,
            wordId = enemy.wordEntry.id,
            isBossStyle = effectiveBoss,
            hp = enemy.hp,
            maxHp = enemy.maxHp,
            displayMode = displayMode,
        )
        val bmp = renderSignboardBitmap(enemy, theme, effectiveBoss, displayMode)
        val cardW = if (isEnglishCard) DEFENSE_CARD_W_M else SIGN_W_M
        val cardH = if (isEnglishCard) DEFENSE_CARD_H_M else SIGN_H_M

        val thickSign = MagicWordPlaque3D.createThickPlaqueEntity(
            namePrefix = "defense_sign_${enemy.id}",
            widthM = cardW,
            heightM = cardH,
            depthM = 0.022f,
            frontBitmap = bmp,
            gemAccent = if (enemy.inDangerZone) MagicWordPlaque3D.GemAccent.RUBY else MagicWordPlaque3D.GemAccent.GOLD,
            includeSlotRing = false,
            own = { owned.add(it) },
        )
        bmp.recycle()

        val signHeight = when {
            isEnglishCard -> DEFENSE_CARD_Y_OFFSET_M
            isBossStyle -> maxOf(enemy.archetype.signboardHeightM, 1.66f)
            else -> enemy.archetype.signboardHeightM
        }
        thickSign.root.components.get<TransformComponent>()?.setPosition(
            Vector3(0f, signHeight, if (isEnglishCard) 0.08f else 0.06f),
        )
        val signCollider = ShapeResource.createBox(Vector3(cardW, cardH, 0.045f)).also {
            owned.add(it)
        }
        thickSign.frontEntity.components.set(CollisionComponent(listOf(signCollider), PhysicsMaterialResource()))
        thickSign.frontEntity.components.set(InteractableComponent())
        root.addChild(thickSign.root)

        return EnemyVisualHandle(
            rootEntity = root,
            modelScaleHolder = modelScaleHolder,
            modelInstance = modelInstance,
            signboardEntity = thickSign.frontEntity,
            signboardMat = thickSign.frontMat,
            signboardTex = thickSign.frontTex,
            ownedResources = owned,
            lastSignboardKey = key,
        )
    }

    fun refreshSignboardIfNeeded(
        handle: EnemyVisualHandle,
        enemy: DefenseEnemyState,
        theme: VoiceDefenseTheme,
        isBossStyle: Boolean = handle.lastSignboardKey.isBossStyle,
        displayMode: SignboardDisplayMode = handle.lastSignboardKey.displayMode,
    ) {
        val effectiveBoss = isBossStyle
        val nextKey = SignboardKey(
            hintLevel = enemy.hintLevel,
            inDanger = enemy.inDangerZone,
            theme = theme,
            wordId = enemy.wordEntry.id,
            isBossStyle = effectiveBoss,
            hp = enemy.hp,
            maxHp = enemy.maxHp,
            displayMode = displayMode,
        )
        if (nextKey == handle.lastSignboardKey) return
        handle.lastSignboardKey = nextKey

        val bmp = renderSignboardBitmap(enemy, theme, effectiveBoss, displayMode)
        val newTex = createSignboardTexture(bmp, "defense_sign_${enemy.id}_${System.nanoTime()}")
        bmp.recycle()
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val oldTex = handle.signboardTex
        if (handle.signboardMat.valid) {
            handle.signboardMat.setBaseColorTextureParameter(MaterialTextureParameter(newTex, sampler))
        }
        handle.signboardTex = newTex
        runCatching { if (oldTex.valid) oldTex.close() }
    }

    fun swapCharacterModel(
        handle: EnemyVisualHandle,
        enemy: DefenseEnemyState,
        theme: VoiceDefenseTheme,
        modelLib: VoiceDefenseModelLibrary,
        forceUppercase: Boolean? = null,
        isBossStyle: Boolean = handle.lastSignboardKey.isBossStyle,
        displayMode: SignboardDisplayMode = handle.lastSignboardKey.displayMode,
    ) {
        handle.modelInstance.release()
        val letter = AlphabetRosterMeta.extractInitialLetter(enemy.wordEntry.word)
        val uppercase = forceUppercase ?: (enemy.archetype == EnemyArchetype.TROOPER || enemy.archetype == EnemyArchetype.HEAVY)
        val nextModel = modelLib.instantiateAlphabetCharacter(letter, uppercase)
        if (nextModel.entity.valid && handle.modelScaleHolder.valid) {
            handle.modelScaleHolder.addChild(nextModel.entity)
        }
        handle.modelInstance = nextModel
        refreshSignboardIfNeeded(handle, enemy, theme, isBossStyle, displayMode)
    }

    fun createPropVisual(
        propId: Long,
        kind: AlphabetPropKind,
        modelLib: VoiceDefenseModelLibrary,
        modelScale: Float = 1.45f,
    ): PropVisualHandle {
        val owned = ArrayList<Resource>()
        val root = Entity().apply {
            setName("alphabet_prop_$propId")
        }
        val holder = Entity().apply {
            setName("alphabet_prop_holder_$propId")
            components.get<TransformComponent>()?.setScaleVector(Vector3(modelScale, modelScale, modelScale))
        }
        root.addChild(holder)

        val modelInstance = modelLib.instantiateProp(kind)
        if (modelInstance.entity.valid) {
            holder.addChild(modelInstance.entity)
        }

        val collider = ShapeResource.createBox(Vector3(0.68f, 0.92f, 0.68f)).also { owned.add(it) }
        root.components.set(CollisionComponent(listOf(collider), PhysicsMaterialResource()))
        root.components.set(InteractableComponent())

        val bmp = renderPropSignboardBitmap(kind)
        val tex = createSignboardTexture(bmp, "prop_sign_$propId")
        bmp.recycle()

        val mesh = createQuadMesh(PROP_SIGN_W_M, PROP_SIGN_H_M, "prop_sign_quad_$propId").also {
            owned.add(it)
        }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val signMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val signEnt = ModelEntity(mesh, signMat).apply {
            setName("prop_sign_ent_$propId")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 0.86f, 0.04f))
            val signCol = ShapeResource.createBox(Vector3(PROP_SIGN_W_M, PROP_SIGN_H_M, 0.04f)).also {
                owned.add(it)
            }
            components.set(CollisionComponent(listOf(signCol), PhysicsMaterialResource()))
            components.set(InteractableComponent())
        }
        root.addChild(signEnt)

        return PropVisualHandle(
            propId = propId,
            kind = kind,
            rootEntity = root,
            modelInstance = modelInstance,
            signboardTex = tex,
            ownedResources = owned,
        )
    }

    fun createDefenseMageVisual(
        context: Context,
        lane: DefenseLane,
        characterId: String,
        displayNameZh: String,
    ): DefenseMageHandle {
        val owned = ArrayList<Resource>()
        val textures = ArrayList<TextureResource>()
        val root = Entity().apply {
            setName("defense_mage_${lane.name}_$characterId")
        }

        val accent = duelThemeColorForCharacter(characterId, isBoss = false)
        val circleBmp = renderDuelMagicCircleBitmap(isHalo = false)
        val circleTex = createSignboardTexture(circleBmp, "defense_mage_circle_$characterId").also {
            textures.add(it)
        }
        circleBmp.recycle()

        val haloBmp = renderDuelMagicCircleBitmap(isHalo = true)
        val haloTex = createSignboardTexture(haloBmp, "defense_mage_halo_$characterId").also {
            textures.add(it)
        }
        haloBmp.recycle()

        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val circleMesh = createQuadMesh(1.18f, 1.18f, "defense_mage_circle_quad_$characterId").also {
            owned.add(it)
        }
        val circleMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(accent)
            setBaseColorTextureParameter(MaterialTextureParameter(circleTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val floorCircle = ModelEntity(circleMesh, circleMat).apply {
            setName("defense_mage_floor_circle_$characterId")
            components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0.055f, 0f))
                setEulerAngles(EulerAngles(-90f, 0f, 0f))
            }
        }
        root.addChild(floorCircle)

        val haloMesh = createQuadMesh(1.32f, 1.32f, "defense_mage_halo_quad_$characterId").also {
            owned.add(it)
        }
        val haloMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(accent.red, accent.green, accent.blue, 0.72f))
            setBaseColorTextureParameter(MaterialTextureParameter(haloTex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val backHalo = ModelEntity(haloMesh, haloMat).apply {
            setName("defense_mage_back_halo_$characterId")
            components.get<TransformComponent>()?.setPosition(Vector3(0f, 1.08f, -0.09f))
        }
        root.addChild(backHalo)

        val standee = createDuelStandeeVisual(
            context = context,
            characterId = characterId,
            isBoss = false,
        )
        if (standee != null && standee.rootEntity.valid) {
            standee.rootEntity.components.get<TransformComponent>()?.apply {
                setPosition(Vector3(0f, 0f, 0f))
                setScaleVector(Vector3(1.0f, 1.0f, 1.0f))
            }
            root.addChild(standee.rootEntity)
        }

        return DefenseMageHandle(
            lane = lane,
            characterId = characterId,
            displayNameZh = displayNameZh,
            rootEntity = root,
            standee = standee,
            floorCircleEntity = floorCircle,
            backHaloEntity = backHalo,
            ownedTextures = textures,
            ownedResources = owned,
        ).also { it.triggerIntro() }
    }

    private fun renderEnglishWordCardBitmap(enemy: DefenseEnemyState): Bitmap {
        val englishWord = enemy.wordEntry.word.trim().ifEmpty { "FIRE" }
        val phonetic = if (enemy.hintLevel >= 1) {
            enemy.wordEntry.reading.trim().ifEmpty { enemy.wordEntry.romajiOrSyllables.trim() }
        } else {
            ""
        }
        return MagicWordPlaque3D.renderP1PlaqueBitmap(
            englishWord = englishWord,
            chineseMeaning = "",
            phoneticOrHint = phonetic,
            gemAccent = if (enemy.inDangerZone) MagicWordPlaque3D.GemAccent.RUBY else MagicWordPlaque3D.GemAccent.GOLD,
            dangerHighlight = enemy.inDangerZone,
            goldWordAccent = true,
            widthPx = DEFENSE_CARD_TEX_W,
            heightPx = DEFENSE_CARD_TEX_H,
        )
    }

    private fun renderSignboardBitmap(
        enemy: DefenseEnemyState,
        theme: VoiceDefenseTheme,
        effectiveBoss: Boolean,
        displayMode: SignboardDisplayMode,
    ): Bitmap {
        if (displayMode == SignboardDisplayMode.ENGLISH_READ_ALOUD) {
            return renderEnglishWordCardBitmap(enemy)
        }
        val bmp = Bitmap.createBitmap(TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(10f, 10f, TEX_W - 10f, TEX_H - 10f)
        val radius = 28f
        val isChallenge = theme == VoiceDefenseTheme.RETRO_DINER

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.shader = if (isChallenge) {
            LinearGradient(
                0f, 0f, 0f, TEX_H.toFloat(),
                Color.parseColor("#241232"),
                Color.parseColor("#110A1C"),
                Shader.TileMode.CLAMP,
            )
        } else {
            LinearGradient(
                0f, 0f, 0f, TEX_H.toFloat(),
                Color.parseColor("#14223B"),
                Color.parseColor("#0B1324"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderColor = when {
            enemy.inDangerZone -> Color.parseColor("#EF4444")
            effectiveBoss -> Color.parseColor("#F59E0B")
            isChallenge -> Color.parseColor("#F43F5E")
            else -> Color.parseColor("#22D3EE")
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (enemy.inDangerZone || effectiveBoss) 11f else 7f
            color = borderColor
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val headerRect = RectF(24f, 22f, TEX_W - 24f, 82f)
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                effectiveBoss -> Color.parseColor("#B91C1C")
                isChallenge -> Color.parseColor("#BE123C")
                else -> Color.parseColor("#0E7490")
            }
        }
        canvas.drawRoundRect(headerRect, 14f, 14f, headerBg)

        val letter = AlphabetRosterMeta.extractInitialLetter(enemy.wordEntry.word)
        val titleZh = AlphabetRosterMeta.letterTitleZh(letter)
        val headerText = if (effectiveBoss) {
            "👑 BOSS · $titleZh 👑"
        } else {
            "★ $titleZh ★"
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFBEB")
            textSize = 33f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(headerText, TEX_W * 0.5f, 64f, headerPaint)

        // Draw segmented 3D HP bar for multi-HP 1v1 Duel opponents & Bosses
        val showHpBar = enemy.maxHp > 1
        if (showHpBar) {
            val totalSegs = enemy.maxHp.coerceIn(1, 8)
            val barLeft = 44f
            val barRight = TEX_W - 44f
            val barTop = 90f
            val barBot = 112f
            val gap = 8f
            val segW = ((barRight - barLeft) - gap * (totalSegs - 1)) / totalSegs
            val filledColor = when {
                enemy.hp <= 1 -> Color.parseColor("#EF4444")
                effectiveBoss -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            }
            val filledPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = filledColor }
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#334155") }
            for (sIdx in 0 until totalSegs) {
                val sx = barLeft + sIdx * (segW + gap)
                canvas.drawRoundRect(
                    RectF(sx, barTop, sx + segW, barBot),
                    6f,
                    6f,
                    if (sIdx < enemy.hp) filledPaint else emptyPaint,
                )
            }
        }

        if (displayMode == SignboardDisplayMode.ENGLISH_READ_ALOUD) {
            val englishWord = enemy.wordEntry.word.trim().ifEmpty { "FIRE" }
            val wordY = if (showHpBar) 202f else 194f
            val wordSize = when {
                englishWord.length <= 6 -> 82f
                englishWord.length <= 10 -> 66f
                englishWord.length <= 14 -> 52f
                else -> 42f
            }
            val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (enemy.inDangerZone) Color.parseColor("#FEF08A") else Color.parseColor("#F8FAFC")
                textSize = wordSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val clippedWord = if (englishWord.length > 18) englishWord.take(17) + "…" else englishWord
            canvas.drawText(clippedWord, TEX_W * 0.5f, wordY, wordPaint)

            val meaning = enemy.wordEntry.meaningZh.trim()
            val clippedMeaning = if (meaning.length > 14) meaning.take(13) + "…" else meaning
            if (enemy.hintLevel >= 1) {
                val pillRect = RectF(46f, 232f, TEX_W - 46f, 314f)
                val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isChallenge) Color.parseColor("#581C87") else Color.parseColor("#0F766E")
                }
                canvas.drawRoundRect(pillRect, 18f, 18f, pillBg)

                val phonetic = enemy.wordEntry.reading.trim()
                    .ifEmpty { enemy.wordEntry.romajiOrSyllables.trim() }
                val pillText = when {
                    phonetic.isNotEmpty() && clippedMeaning.isNotEmpty() -> "$phonetic · $clippedMeaning"
                    phonetic.isNotEmpty() -> phonetic
                    clippedMeaning.isNotEmpty() -> clippedMeaning
                    else -> englishWord
                }
                val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#FDE68A")
                    textSize = if (pillText.length > 18) 30f else 36f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(pillText, TEX_W * 0.5f, 286f, hintPaint)
            } else if (clippedMeaning.isNotEmpty()) {
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#CBD5E1")
                    textSize = 32f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(clippedMeaning, TEX_W * 0.5f, 286f, subPaint)
            }
            return bmp
        }

        val hintText = VoiceDefenseEngine.formatHintText(enemy.wordEntry.word, enemy.hintLevel)
        val meaning = enemy.wordEntry.meaningZh.trim()

        val meaningY = when {
            showHpBar && hintText.isEmpty() -> 236f
            showHpBar -> 196f
            hintText.isEmpty() -> 224f
            else -> 188f
        }
        val meaningSize = when {
            meaning.length <= 4 -> 88f
            meaning.length <= 7 -> 68f
            meaning.length <= 10 -> 54f
            else -> 44f
        }
        val meaningPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = meaningSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val clippedMeaning = if (meaning.length > 14) meaning.take(13) + "…" else meaning
        canvas.drawText(clippedMeaning, TEX_W * 0.5f, meaningY, meaningPaint)

        if (hintText.isNotEmpty()) {
            val pillRect = RectF(46f, 232f, TEX_W - 46f, 314f)
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isChallenge) Color.parseColor("#581C87") else Color.parseColor("#0F766E")
            }
            canvas.drawRoundRect(pillRect, 18f, 18f, pillBg)

            val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FDE68A")
                textSize = if (hintText.length > 18) 32f else 40f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(hintText, TEX_W * 0.5f, 287f, hintPaint)
        }

        return bmp
    }

    private fun renderPropSignboardBitmap(kind: AlphabetPropKind): Bitmap {
        val bmp = Bitmap.createBitmap(PROP_TEX_W, PROP_TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(8f, 8f, PROP_TEX_W - 8f, PROP_TEX_H - 8f)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, PROP_TEX_H.toFloat(),
                Color.parseColor("#182538"),
                Color.parseColor("#0B1220"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, 24f, 24f, bgPaint)

        val accentHex = when (kind) {
            AlphabetPropKind.BARREL -> "#F97316"
            AlphabetPropKind.HOURGLASS -> "#38BDF8"
            AlphabetPropKind.MEDKIT -> "#22C55E"
            AlphabetPropKind.EMP -> "#A855F7"
            AlphabetPropKind.AMMO -> "#FACC15"
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 8f
            color = Color.parseColor(accentHex)
        }
        canvas.drawRoundRect(rect, 24f, 24f, borderPaint)

        val cmdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(accentHex)
            textSize = 54f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("▶ ${kind.triggerWord}", PROP_TEX_W * 0.5f, 94f, cmdPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(kind.labelZh, PROP_TEX_W * 0.5f, 154f, titlePaint)

        val effPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${kind.effectZh} (喊词或点击)", PROP_TEX_W * 0.5f, 202f, effPaint)

        return bmp
    }

    fun createWordMissileVisual(
        displayText: String,
        letterBadge: String,
        isBoss: Boolean,
    ): WordMissileHandle {
        val owned = ArrayList<Resource>()
        val root = Entity().apply {
            setName("word_missile_${System.nanoTime()}")
        }
        val bmp = renderWordMissileBitmap(displayText, letterBadge, isBoss)
        val tex = createSignboardTexture(bmp, "word_missile_tex_${System.nanoTime()}")
        bmp.recycle()

        val quad = createQuadMesh(MISSILE_W_M, MISSILE_H_M, "word_missile_quad").also {
            owned.add(it)
        }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }

        val frontMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val midMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(if (isBoss) Color4(1.0f, 0.68f, 0.14f, 1f) else Color4(1.0f, 0.24f, 0.36f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val backMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(if (isBoss) Color4(0.85f, 0.32f, 0.06f, 1f) else Color4(0.75f, 0.08f, 0.16f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val layerSpecs = listOf(
            frontMat to 0.0f,
            midMat to -0.016f,
            backMat to -0.032f,
        )
        for ((idx, pair) in layerSpecs.withIndex()) {
            val layerEnt = ModelEntity(quad, pair.first).apply {
                setName("word_missile_layer_$idx")
                components.get<TransformComponent>()?.setPosition(Vector3(0f, 0f, pair.second))
            }
            root.addChild(layerEnt)
        }
        return WordMissileHandle(rootEntity = root, tex = tex, ownedResources = owned)
    }

    private fun renderWordMissileBitmap(
        displayText: String,
        letterBadge: String,
        isBoss: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(MISSILE_TEX_W, MISSILE_TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(8f, 8f, MISSILE_TEX_W - 8f, MISSILE_TEX_H - 8f)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (isBoss) {
                LinearGradient(
                    0f, 0f, 0f, MISSILE_TEX_H.toFloat(),
                    Color.parseColor("#4C0D12"),
                    Color.parseColor("#240705"),
                    Shader.TileMode.CLAMP,
                )
            } else {
                LinearGradient(
                    0f, 0f, 0f, MISSILE_TEX_H.toFloat(),
                    Color.parseColor("#450A22"),
                    Color.parseColor("#1D0410"),
                    Shader.TileMode.CLAMP,
                )
            }
        }
        canvas.drawRoundRect(rect, 34f, 34f, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f
            color = if (isBoss) Color.parseColor("#FBBF24") else Color.parseColor("#FB7185")
        }
        canvas.drawRoundRect(rect, 34f, 34f, borderPaint)

        // Top-left letter badge pill
        val cleanBadge = letterBadge.trim().ifEmpty { "!" }.take(2)
        val pillRect = RectF(22f, 20f, 114f, 68f)
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isBoss) Color.parseColor("#D97706") else Color.parseColor("#E11D48")
        }
        canvas.drawRoundRect(pillRect, 16f, 16f, pillBg)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFBEB")
            textSize = 32f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(cleanBadge, 68f, 55f, badgePaint)

        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isBoss) Color.parseColor("#FDE68A") else Color.parseColor("#FDA4AF")
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(if (isBoss) "👑 BOSS弹幕 · 喊英文弹反" else "⚡ 言灵弹 · 喊英文击碎", MISSILE_TEX_W - 24f, 52f, tagPaint)

        val cleanText = displayText.trim().ifEmpty { "FIRE" }.take(6)
        val wordSize = when {
            cleanText.length <= 2 -> 86f
            cleanText.length <= 4 -> 72f
            else -> 58f
        }
        val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isBoss) Color.parseColor("#FEF08A") else Color.WHITE
            textSize = wordSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(cleanText, MISSILE_TEX_W * 0.5f, 162f, wordPaint)

        return bmp
    }

    fun createAgentBadgeVisual(
        letter: Char?,
        isBoss: Boolean,
        hp: Int,
        maxHp: Int,
    ): AgentBadgeHandle {
        val owned = ArrayList<Resource>()
        val root = Entity().apply {
            setName("agent_badge_${System.nanoTime()}")
        }
        val key = AgentBadgeKey(letter = letter, isBoss = isBoss, hp = hp, maxHp = maxHp)
        val bmp = renderAgentBadgeBitmap(letter, isBoss, hp, maxHp)
        val tex = createSignboardTexture(bmp, "agent_badge_tex_${System.nanoTime()}")
        bmp.recycle()

        val quad = createQuadMesh(AGENT_BADGE_W_M, AGENT_BADGE_H_M, "agent_badge_quad").also {
            owned.add(it)
        }
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setBaseColorTextureParameter(MaterialTextureParameter(tex, sampler))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
            setApplyToneMapping(false)
        }.also { owned.add(it) }

        val cardEnt = ModelEntity(quad, mat).apply {
            setName("agent_badge_card")
        }
        root.addChild(cardEnt)
        return AgentBadgeHandle(
            rootEntity = root,
            mat = mat,
            tex = tex,
            ownedResources = owned,
            lastKey = key,
        )
    }

    fun refreshAgentBadgeIfNeeded(
        handle: AgentBadgeHandle,
        letter: Char?,
        isBoss: Boolean,
        hp: Int,
        maxHp: Int,
    ) {
        val nextKey = AgentBadgeKey(letter = letter, isBoss = isBoss, hp = hp, maxHp = maxHp)
        if (nextKey == handle.lastKey) return
        handle.lastKey = nextKey
        val bmp = renderAgentBadgeBitmap(letter, isBoss, hp, maxHp)
        val newTex = createSignboardTexture(bmp, "agent_badge_tex_${System.nanoTime()}")
        bmp.recycle()
        val sampler = MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        val oldTex = handle.tex
        if (handle.mat.valid) {
            handle.mat.setBaseColorTextureParameter(MaterialTextureParameter(newTex, sampler))
        }
        handle.tex = newTex
        runCatching { if (oldTex.valid) oldTex.close() }
    }

    private fun renderAgentBadgeBitmap(
        letter: Char?,
        isBoss: Boolean,
        hp: Int,
        maxHp: Int,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(AGENT_BADGE_TEX_W, AGENT_BADGE_TEX_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(6f, 6f, AGENT_BADGE_TEX_W - 6f, AGENT_BADGE_TEX_H - 6f)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, AGENT_BADGE_TEX_H.toFloat(),
                if (isBoss) Color.parseColor("#3B1219") else Color.parseColor("#0F1D32"),
                if (isBoss) Color.parseColor("#1B090C") else Color.parseColor("#08101E"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (isBoss) 8f else 6f
            color = if (isBoss) Color.parseColor("#F59E0B") else Color.parseColor("#22D3EE")
        }
        canvas.drawRoundRect(rect, 22f, 22f, borderPaint)

        val ch = letter
        val label = when {
            isBoss && (ch == null || ch == '*') -> "👑 BOSS · 无限尊主 ∞"
            isBoss && ch != null -> "👑 BOSS · ${ch.uppercaseChar()} · ${AlphabetRosterMeta.letterTitleZh(ch)}"
            ch != null && ch in 'a'..'z' -> "🕶️ ${ch.uppercaseChar()} · ${AlphabetRosterMeta.letterTitleZh(ch)}"
            else -> "🕶️ 字母特工"
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isBoss) Color.parseColor("#FEF08A") else Color.parseColor("#F8FAFC")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label, AGENT_BADGE_TEX_W * 0.5f, 58f, titlePaint)

        val totalSegs = maxHp.coerceIn(1, 8)
        val clampedHp = hp.coerceIn(0, totalSegs)
        val barLeft = 28f
        val barRight = AGENT_BADGE_TEX_W - 28f
        val barTop = 82f
        val barBot = 114f
        val gap = 8f
        val segW = ((barRight - barLeft) - gap * (totalSegs - 1)) / totalSegs
        val filledColor = when {
            clampedHp <= 1 -> Color.parseColor("#EF4444")
            isBoss -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#22C55E")
        }
        val filledPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = filledColor }
        val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#334155") }
        for (idx in 0 until totalSegs) {
            val sx = barLeft + idx * (segW + gap)
            canvas.drawRoundRect(
                RectF(sx, barTop, sx + segW, barBot),
                7f,
                7f,
                if (idx < clampedHp) filledPaint else emptyPaint,
            )
        }

        return bmp
    }

    private fun createSignboardTexture(bitmap: Bitmap, name: String): TextureResource {
        return TextureResource(
            bitmap,
            TextureCreateOption().apply {
                this.name = name
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                mipmapMode = TextureMipmapMode.NONE
            },
        )
    }

    private fun createQuadMesh(widthM: Float, heightM: Float, name: String): MeshResource {
        val topV = CurvedPageMeshBuilder.detectBitmapTopV()
        val botV = 1f - topV
        val hw = widthM * 0.5f
        val hh = heightM * 0.5f
        val n = Vector3(0f, 0f, 1f)
        val model = MeshModel(
            positions = listOf(
                Vector3(-hw, -hh, 0f),
                Vector3(hw, -hh, 0f),
                Vector3(hw, hh, 0f),
                Vector3(-hw, hh, 0f),
            ),
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            normals = listOf(n, n, n, n),
            uv0 = listOf(
                Vector2(0f, botV),
                Vector2(1f, botV),
                Vector2(1f, topV),
                Vector2(0f, topV),
            ),
        )
        return MeshResource.createWithMeshModel(model = model, bounds = null, name = "${name}_mesh")
    }
}
