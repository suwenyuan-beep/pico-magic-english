package com.echoloci.spatial.audio

import com.echoloci.spatial.game.VoiceAgentGameLogic
import com.echoloci.spatial.model.ShadowingFontStyle
import com.echoloci.spatial.model.UserSettings
import com.echoloci.spatial.model.VoiceAgentHudState
import com.echoloci.spatial.model.VoiceCannonLaunchMode
import com.echoloci.spatial.model.WordEntry
import com.echoloci.spatial.scene.AimVec3
import com.echoloci.spatial.scene.CurvedPageMeshBuilder
import com.echoloci.spatial.scene.HandGravityGestureMath
import com.echoloci.spatial.scene.RoomMeshChunk
import com.echoloci.spatial.scene.RoomMeshTriangle
import com.echoloci.spatial.scene.RoomSurfaceKind
import com.echoloci.spatial.scene.RoomSurfacePatch
import com.echoloci.spatial.scene.SpatialRoomCollider
import com.echoloci.spatial.scene.VoiceCannonAimMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class VoiceCannonUtilsTest {

    @Test
    fun `loudness mapper scales monotonically from whisper floor to shout ceiling`() {
        val quietScale = VoiceLoudnessMapper.computeScale(0f)
        val belowFloorScale = VoiceLoudnessMapper.computeScale(0.004f)
        val midScale = VoiceLoudnessMapper.computeScale(0.06f)
        val loudScale = VoiceLoudnessMapper.computeScale(0.16f)
        val maxScale = VoiceLoudnessMapper.computeScale(0.50f)

        assertEquals(VoiceLoudnessMapper.MIN_SCALE, quietScale, 1e-4f)
        assertEquals(VoiceLoudnessMapper.MIN_SCALE, belowFloorScale, 1e-4f)
        assertTrue("Mid speech scale should exceed quiet scale", midScale > quietScale + 0.3f)
        assertTrue("Loud shout scale should exceed normal speech scale", loudScale > midScale + 0.3f)
        assertEquals(VoiceLoudnessMapper.MAX_SCALE, maxScale, 1e-4f)
    }

    @Test
    fun `computeRms returns accurate RMS amplitude`() {
        assertEquals(0f, VoiceLoudnessMapper.computeRms(FloatArray(0)), 1e-6f)
        val constant = FloatArray(128) { 0.25f }
        assertEquals(0.25f, VoiceLoudnessMapper.computeRms(constant), 1e-5f)
        val alternating = FloatArray(100) { if (it % 2 == 0) 0.5f else -0.5f }
        assertEquals(0.5f, VoiceLoudnessMapper.computeRms(alternating), 1e-5f)
    }

    @Test
    fun `cleanSenseVoiceText strips control tags and edge punctuation cleanly`() {
        assertEquals(
            "Hello world",
            VoiceLoudnessMapper.cleanSenseVoiceText("<|en|><|NEUTRAL|><|Speech|><|woitn|>  Hello   world! "),
        )
        assertEquals(
            "さくら",
            VoiceLoudnessMapper.cleanSenseVoiceText("<|ja|><|NEUTRAL|> さくら。"),
        )
        assertEquals(
            "",
            VoiceLoudnessMapper.cleanSenseVoiceText("<|nospeech|><|EMO_UNKNOWN|> ... ！ "),
        )
    }

    @Test
    fun `hinged arched sheet has unit normals, positive arch, and readable back UVs`() {
        val sheet = CurvedPageMeshBuilder.buildHingedArchedSheet(
            paperWidthM = 0.40f,
            paperHeightM = 0.48f,
            archHeightM = 0.034f,
            topV = 0f,
            cols = 12,
            rows = 4,
        )

        val cols = 12
        val midRow = 2
        val spineIdx = midRow * (cols + 1) + 0
        val centerIdx = midRow * (cols + 1) + 6
        val outerIdx = midRow * (cols + 1) + cols

        // Arch bows cleanly forward (+Z) at center while pinned to 0 at spine & outer edge
        assertEquals(0f, sheet.front.positions[spineIdx * 3 + 2], 1e-4f)
        assertEquals(0.034f, sheet.front.positions[centerIdx * 3 + 2], 1e-4f)
        assertEquals(0f, sheet.front.positions[outerIdx * 3 + 2], 1e-4f)

        // Back UVs flip horizontally so landing at -174 deg reads left-to-right
        assertEquals(1f, sheet.back.uvs[spineIdx * 2], 1e-4f)
        assertEquals(0f, sheet.back.uvs[outerIdx * 2], 1e-4f)

        // Normals stay unit length everywhere
        val nCount = sheet.front.normals.size / 3
        for (i in 0 until nCount) {
            val nx = sheet.front.normals[i * 3]
            val ny = sheet.front.normals[i * 3 + 1]
            val nz = sheet.front.normals[i * 3 + 2]
            val mag = hypot(hypot(nx.toDouble(), ny.toDouble()), nz.toDouble())
            assertTrue("Front normal must be unit length, was $mag", abs(mag - 1.0) < 0.01)
        }
    }

    @Test
    fun `splitUtteranceForLaunch supports both whole-sentence and word-by-word modes`() {
        val raw = "<|en|><|NEUTRAL|>  Hello,   brave   new world! "
        assertEquals(
            listOf("Hello, brave new world"),
            VoiceLoudnessMapper.splitUtteranceForLaunch(raw, wordByWord = false),
        )
        assertEquals(
            listOf("Hello", "brave", "new", "world"),
            VoiceLoudnessMapper.splitUtteranceForLaunch(raw, wordByWord = true),
        )
        assertEquals(
            emptyList<String>(),
            VoiceLoudnessMapper.splitUtteranceForLaunch("<|nospeech|> ... ", wordByWord = true),
        )
    }

    @Test
    fun `userSettings voiceCannonWordByWord defaults false and font styles cycle`() {
        assertFalse(UserSettings().voiceCannonWordByWord)
        assertEquals(VoiceCannonLaunchMode.PHRASE, UserSettings().voiceCannonLaunchMode)
        val first = ShadowingFontStyle.SANS_BOLD
        var cur = first
        repeat(ShadowingFontStyle.entries.size) {
            cur = cur.next()
        }
        assertEquals(first, cur)
    }

    @Test
    fun `splitUtteranceForMode handles 15-word phrase without char limit and 15-word burst`() {
        val sixteenWords = (1..16).joinToString(" ") { "word$it" }
        val phraseOut = VoiceLoudnessMapper.splitUtteranceForMode(
            rawText = sixteenWords,
            mode = VoiceCannonLaunchMode.PHRASE,
        )
        assertEquals(1, phraseOut.size)
        val expected15 = (1..15).joinToString(" ") { "word$it" }
        assertEquals(expected15, phraseOut[0])
        assertTrue(phraseOut[0].length > 80)

        val wordOut = VoiceLoudnessMapper.splitUtteranceForMode(
            rawText = sixteenWords,
            mode = VoiceCannonLaunchMode.WORD_BY_WORD,
        )
        assertEquals(15, wordOut.size)
        assertEquals("word15", wordOut.last())
    }

    @Test
    fun `asr conditioning strips hallucinations and pads quiet normalized audio`() {
        assertEquals("courage", VoiceLoudnessMapper.cleanSenseVoiceText("[BLANK_AUDIO] (music) courage!"))
        assertTrue(VoiceLoudnessMapper.isLikelyQuietHallucination("thank you", 0.009f))
        assertFalse(VoiceLoudnessMapper.isLikelyQuietHallucination("thank you", 0.05f))

        val pre = FloatArray(160) { 0.01f }
        val seg = FloatArray(320) { 0.12f }
        val prepared = VoiceLoudnessMapper.prepareAudioForWhisper(seg, pre, padSamples = 200)
        assertEquals(200 + 160 + 320 + 200, prepared.size)
        assertEquals(0f, prepared[0], 1e-6f)
        assertEquals(0f, prepared.last(), 1e-6f)
        assertTrue("Quiet speech should be boosted for Whisper", prepared[400] > 0.80f)
    }

    @Test
    fun `loudness contrast spans at least 4x from whisper to shout`() {
        val ratio = VoiceLoudnessMapper.MAX_SCALE / VoiceLoudnessMapper.MIN_SCALE
        assertTrue("Expected wide whisper-vs-shout ratio >= 4.0, was $ratio", ratio >= 4.0f)
    }

    @Test
    fun `resolveGazeWorldRay supports world-space, head-local, and rejects out-of-cone outliers`() {
        val hmdPos = AimVec3(0.4f, 1.55f, -0.3f)
        val hmdFwd = AimVec3(0f, 0f, -1f)

        // Case 1: World-space eye pose located right near HMD pose
        val eyeWorldPos = AimVec3(0.41f, 1.56f, -0.31f)
        val eyeWorldDir = AimVec3(0.25f, 0.12f, -0.96f).normalized()
        val resWorld = VoiceCannonAimMath.resolveGazeWorldRay(
            eyePos = eyeWorldPos,
            eyeFwdWorld = eyeWorldDir,
            hmdPos = hmdPos,
            hmdFwd = hmdFwd,
            hmdRotatedEyePos = eyeWorldPos,
            hmdRotatedEyeFwd = eyeWorldDir,
        )
        assertNotNull(resWorld)
        assertEquals(eyeWorldPos.x, resWorld!!.first.x, 1e-4f)
        assertEquals(eyeWorldDir.x, resWorld.second.x, 1e-4f)

        // Case 2: Head-local eye pose centered near (0, 0, 0)
        val eyeLocalPos = AimVec3(0.02f, 0.01f, -0.02f)
        val eyeLocalRotatedOffset = AimVec3(0.02f, 0.01f, 0.02f)
        val rotatedFwd = AimVec3(-0.30f, 0.05f, -0.95f).normalized()
        val resLocal = VoiceCannonAimMath.resolveGazeWorldRay(
            eyePos = eyeLocalPos,
            eyeFwdWorld = AimVec3(0f, 0f, -1f),
            hmdPos = hmdPos,
            hmdFwd = hmdFwd,
            hmdRotatedEyePos = eyeLocalRotatedOffset,
            hmdRotatedEyeFwd = rotatedFwd,
        )
        assertNotNull(resLocal)
        assertEquals(0.42f, resLocal!!.first.x, 1e-4f)
        assertEquals(rotatedFwd.x, resLocal.second.x, 1e-4f)

        // Case 3: Out-of-cone garbage ray pointing behind head forward is rejected
        val invalidBehind = VoiceCannonAimMath.resolveGazeWorldRay(
            eyePos = eyeWorldPos,
            eyeFwdWorld = AimVec3(0f, 0f, 1f),
            hmdPos = hmdPos,
            hmdFwd = hmdFwd,
            hmdRotatedEyePos = eyeWorldPos,
            hmdRotatedEyeFwd = AimVec3(0f, 0f, 1f),
        )
        assertNull(invalidBehind)
    }

    @Test
    fun `computeConvergedLaunchDir converges mouth shot onto gaze target`() {
        val mouthPos = AimVec3(0f, 1.38f, -0.15f)
        val gazeOrigin = AimVec3(0f, 1.54f, -0.10f)
        val gazeDir = AimVec3(0.32f, 0.14f, -0.94f).normalized()
        val dist = 1.85f
        val target = AimVec3(
            gazeOrigin.x + gazeDir.x * dist,
            gazeOrigin.y + gazeDir.y * dist,
            gazeOrigin.z + gazeDir.z * dist,
        )
        val launchDir = VoiceCannonAimMath.computeConvergedLaunchDir(
            mouthPos = mouthPos,
            gazeOrigin = gazeOrigin,
            gazeDir = gazeDir,
            convergenceDistM = dist,
        )
        val expectedDir = AimVec3(
            target.x - mouthPos.x,
            target.y - mouthPos.y,
            target.z - mouthPos.z,
        ).normalized()
        assertEquals(1f, launchDir.length(), 1e-4f)
        assertEquals(expectedDir.x, launchDir.x, 1e-4f)
        assertEquals(expectedDir.y, launchDir.y, 1e-4f)
        assertEquals(expectedDir.z, launchDir.z, 1e-4f)
    }

    @Test
    fun `computeConvergedLaunchDir eliminates vertical parallax when eye is above mouth`() {
        val mouthPos = AimVec3(0f, 1.38f, -0.32f)
        val eyeOrigin = AimVec3(0f, 1.50f, 0f)
        val gazeDir = AimVec3(0f, 0f, -1f)
        val convDist = 3.0f
        val dir = VoiceCannonAimMath.computeConvergedLaunchDir(
            mouthPos = mouthPos,
            gazeOrigin = eyeOrigin,
            gazeDir = gazeDir,
            convergenceDistM = convDist,
        )
        assertTrue("Upward pitch component required to converge at eye level", dir.y > 0.03f)
        val t = (eyeOrigin.z + gazeDir.z * convDist - mouthPos.z) / dir.z
        val hitY = mouthPos.y + dir.y * t
        assertEquals(eyeOrigin.y, hitY, 1e-4f)
    }

    @Test
    fun `sound rapid letters mode parses id and extracts uppercase letters`() {
        assertEquals(
            VoiceCannonLaunchMode.SOUND_RAPID_LETTERS,
            VoiceCannonLaunchMode.fromId("rapid_letters"),
        )
        assertEquals(
            listOf("A", "B", "C", "D"),
            VoiceLoudnessMapper.splitUtteranceForMode(
                rawText = "ab-cd!",
                mode = VoiceCannonLaunchMode.SOUND_RAPID_LETTERS,
            ),
        )
    }

    @Test
    fun `wordbook letter stream emits uppercase spelling order seamlessly and wraps`() {
        val stream = WordbookLetterStream()
        stream.updateWords(listOf("hi-2!", "go", "中文", "OK"), sourceKey = "book1")

        val emitted = (1..8).map { stream.nextLetter() }
        assertEquals(listOf("H", "I", "G", "O", "O", "K", "H", "I"), emitted.map { it.letter })
        assertEquals(listOf("hi-2!", "hi-2!", "go", "go", "OK", "OK", "hi-2!", "hi-2!"), emitted.map { it.sourceWord })

        // Unchanged sourceKey preserves cursor position
        stream.updateWords(listOf("hi-2!", "go", "中文", "OK"), sourceKey = "book1")
        assertEquals("G", stream.nextLetter().letter)

        // Empty or non-ASCII word list falls back cleanly
        stream.updateWords(listOf("123", "你好"), sourceKey = "empty_book")
        assertEquals("S", stream.nextLetter().letter)
    }

    @Test
    fun `voice sound trigger gate triggers immediately, holds brief dips, and releases on silence`() {
        val gate = VoiceSoundTriggerGate()

        // Quiet floor does not trigger
        assertFalse(gate.onAudioFrame(0.008f, nowMs = 100L))
        assertFalse(gate.isFiring(nowMs = 100L))

        // Sound crosses triggerOn -> immediate trigger
        assertTrue(gate.onAudioFrame(0.030f, nowMs = 132L))
        assertTrue(gate.isFiring(nowMs = 148L))

        // Short micro-dip (< 95ms hold) stays active
        assertTrue(gate.onAudioFrame(0.005f, nowMs = 180L))
        assertTrue(gate.isFiring(nowMs = 200L))

        // Silence exceeding 95ms releases
        assertFalse(gate.onAudioFrame(0.005f, nowMs = 230L))
        assertFalse(gate.isFiring(nowMs = 230L))

        // Re-trigger then go stale (> 240ms without audio frames) -> auto-stops
        assertTrue(gate.onAudioFrame(0.045f, nowMs = 300L))
        assertTrue(gate.isFiring(nowMs = 500L))
        assertFalse(gate.isFiring(nowMs = 550L))
    }

    @Test
    fun `agent logic shuffles deck, picks unique random A-Z letters, avoids immediate word repeat, and handles multi-kill Boss thresholds`() {
        val sortedAZ = ('a'..'z').mapIndexed { idx, ch ->
            WordEntry(id = "az_$idx", word = "${ch}word", meaningZh = "释义$ch")
        }
        val shuffled = VoiceAgentGameLogic.buildShuffledWordDeck(sortedAZ, Random(42))
        assertEquals(26, shuffled.size)
        assertFalse("Agent deck must be shuffled", shuffled.map { it.word } == sortedAZ.map { it.word })

        val bag = ArrayList<Char>()
        val active = mutableSetOf('a', 'b')
        val picked = (1..24).map {
            val ch = VoiceAgentGameLogic.pickNextRandomLetter(active, bag, Random(9))
            active.add(ch)
            ch
        }
        assertEquals(24, picked.toSet().size)
        assertFalse(picked.any { it == 'a' || it == 'b' })

        val sameLetterDeck = listOf(
            WordEntry(id = "k1", word = "knight", meaningZh = "骑士"),
            WordEntry(id = "k2", word = "kindle", meaningZh = "点燃"),
            WordEntry(id = "k3", word = "kernel", meaningZh = "核心"),
            WordEntry(id = "m1", word = "meteor", meaningZh = "流星"),
        )
        val usedIds = mutableSetOf<String>()
        val drawnIds = (1..3).mapNotNull {
            VoiceAgentGameLogic.pickAttackWordForLetter('k', sameLetterDeck, usedIds, Random(5))?.id
        }
        assertEquals(setOf("k1", "k2", "k3"), drawnIds.toSet())
        // Wraps cleanly after all 'k' words are consumed
        val wrapped = VoiceAgentGameLogic.pickAttackWordForLetter('k', sameLetterDeck, usedIds, Random(5))
        assertNotNull(wrapped)
        assertTrue(wrapped!!.id in setOf("k1", "k2", "k3"))

        // Multi-kill jump from 4 -> 6 (e.g. barrel blast) must not skip Boss threshold 5
        assertFalse(VoiceAgentGameLogic.shouldSpawnBoss(kills = 4, nextBossKillThreshold = 5, hasActiveBoss = false))
        assertTrue(VoiceAgentGameLogic.shouldSpawnBoss(kills = 6, nextBossKillThreshold = 5, hasActiveBoss = false))
        assertFalse(VoiceAgentGameLogic.shouldSpawnBoss(kills = 6, nextBossKillThreshold = 5, hasActiveBoss = true))
        val nextThreshold = VoiceAgentGameLogic.advanceBossKillThreshold(currentThreshold = 5, kills = 6)
        assertEquals(10, nextThreshold)

        assertEquals(0, UserSettings().voiceAgentBestScore)
        assertFalse(VoiceAgentHudState().statusBanner.contains("红弹"))
    }

    @Test
    fun `hand gravity gesture classifies fist, index-pointing directional fire, and open-palm blast distinctly`() {
        val palm = AimVec3(0f, 1.30f, -0.40f)
        val fist = HandGravityGestureMath.HandJointSample(
            palm = palm,
            indexProximal = AimVec3(0f, 1.32f, -0.44f),
            indexTip = AimVec3(0f, 1.31f, -0.45f),
            middleTip = AimVec3(0.01f, 1.30f, -0.45f),
            ringTip = AimVec3(-0.01f, 1.29f, -0.44f),
            littleTip = AimVec3(-0.02f, 1.28f, -0.44f),
        )
        assertEquals(
            HandGravityGestureMath.HandPoseAction.FIST,
            HandGravityGestureMath.classify(fist, isGathering = false).action,
        )

        // Extend ONLY index finger pointing forward (-Z) and slightly upward (+Y)
        val prox = AimVec3(0.0f, 1.33f, -0.45f)
        val tip = AimVec3(0.0f, 1.35f, -0.52f)
        val pointSample = HandGravityGestureMath.HandJointSample(
            palm = palm,
            indexProximal = prox,
            indexTip = tip,
            middleTip = AimVec3(0.01f, 1.30f, -0.45f),
            ringTip = AimVec3(0.02f, 1.29f, -0.44f),
            littleTip = AimVec3(0.03f, 1.28f, -0.43f),
        )
        // Requires gathering to trigger directional release; while not gathering it's NONE
        assertEquals(
            HandGravityGestureMath.HandPoseAction.NONE,
            HandGravityGestureMath.classify(pointSample, isGathering = false).action,
        )
        val pointRes = HandGravityGestureMath.classify(pointSample, isGathering = true)
        assertEquals(HandGravityGestureMath.HandPoseAction.POINT_FIRE, pointRes.action)
        assertNotNull(pointRes.pointDir)
        assertNotNull(pointRes.pointOrigin)
        val expectedDir = AimVec3(tip.x - prox.x, tip.y - prox.y, tip.z - prox.z).normalized()
        assertEquals(expectedDir.x, pointRes.pointDir!!.x, 1e-4f)
        assertEquals(expectedDir.y, pointRes.pointDir!!.y, 1e-4f)
        assertEquals(expectedDir.z, pointRes.pointDir!!.z, 1e-4f)

        // Open palm extends middle & ring -> triggers OPEN_BLAST, NOT POINT_FIRE
        val openSample = HandGravityGestureMath.HandJointSample(
            palm = palm,
            indexProximal = prox,
            indexTip = tip,
            middleTip = AimVec3(0.0f, 1.39f, -0.47f),
            ringTip = AimVec3(0.03f, 1.38f, -0.46f),
            littleTip = AimVec3(0.06f, 1.36f, -0.44f),
        )
        assertEquals(
            HandGravityGestureMath.HandPoseAction.OPEN_BLAST,
            HandGravityGestureMath.classify(openSample, isGathering = true).action,
        )
    }

    @Test
    fun `spatial room collider bounces off floor, ceiling, finite vertical wall, and scanned mesh triangles`() {
        val floor = RoomSurfacePatch.fromBasis(
            center = AimVec3(0f, 0.2f, 0f),
            normal = AimVec3(0f, 1f, 0f),
            uAxis = AimVec3(1f, 0f, 0f),
            vAxis = AimVec3(0f, 0f, 1f),
            halfU = 4f,
            halfV = 4f,
            kind = RoomSurfaceKind.FLOOR,
        )
        val ceiling = RoomSurfacePatch.fromBasis(
            center = AimVec3(0f, 2.7f, 0f),
            normal = AimVec3(0f, -1f, 0f),
            uAxis = AimVec3(1f, 0f, 0f),
            vAxis = AimVec3(0f, 0f, 1f),
            halfU = 4f,
            halfV = 4f,
            kind = RoomSurfaceKind.CEILING,
        )
        val frontWall = RoomSurfacePatch.fromBasis(
            center = AimVec3(0f, 1.4f, -2.5f),
            normal = AimVec3(0f, 0f, 1f),
            uAxis = AimVec3(1f, 0f, 0f),
            vAxis = AimVec3(0f, 1f, 0f),
            halfU = 1.5f,
            halfV = 1.2f,
            kind = RoomSurfaceKind.WALL,
        )
        val meshTri = RoomMeshTriangle(
            v0 = AimVec3(1.5f, 0.5f, -1.0f),
            v1 = AimVec3(1.5f, 2.0f, -1.0f),
            v2 = AimVec3(1.5f, 1.2f, 1.0f),
            normal = AimVec3(-1f, 0f, 0f),
        )
        val collider = SpatialRoomCollider(
            patches = listOf(floor, ceiling, frontWall),
            meshChunks = listOf(RoomMeshChunk.fromTriangles(listOf(meshTri))),
        )

        // Floor bounce
        val floorHit = collider.resolveBounce(
            pos = AimVec3(0f, 0.26f, -1.0f),
            vel = AimVec3(0.2f, -2.0f, 0f),
            radius = 0.12f,
            restitution = 0.8f,
        )
        assertNotNull(floorHit)
        assertEquals(RoomSurfaceKind.FLOOR, floorHit!!.surfaceKind)
        assertTrue(floorHit.newVel.y > 1.4f)
        assertTrue(floorHit.newPos.y >= 0.32f)

        // Ceiling bounce
        val ceilingHit = collider.resolveBounce(
            pos = AimVec3(0f, 2.65f, -1.0f),
            vel = AimVec3(0f, 1.8f, 0f),
            radius = 0.12f,
            restitution = 0.75f,
        )
        assertNotNull(ceilingHit)
        assertEquals(RoomSurfaceKind.CEILING, ceilingHit!!.surfaceKind)
        assertTrue(ceilingHit.newVel.y < -1.0f)

        // Vertical wall bounce inside wall extent
        val wallHit = collider.resolveBounce(
            pos = AimVec3(0.4f, 1.4f, -2.44f),
            vel = AimVec3(0f, 0f, -3.5f),
            radius = 0.12f,
            restitution = 0.8f,
        )
        assertNotNull(wallHit)
        assertEquals(RoomSurfaceKind.WALL, wallHit!!.surfaceKind)
        assertTrue(wallHit.newVel.z > 2.5f)

        // Outside vertical wall lateral extent (x = 3.2m > halfU = 1.5m) -> no hit
        val missWall = collider.resolveBounce(
            pos = AimVec3(3.2f, 1.4f, -2.44f),
            vel = AimVec3(0f, 0f, -3.5f),
            radius = 0.12f,
            restitution = 0.8f,
        )
        assertNull(missWall)

        // Scanned MeshTriangle bounce
        val meshHit = collider.resolveBounce(
            pos = AimVec3(1.44f, 1.2f, 0.0f),
            vel = AimVec3(2.8f, 0f, 0f),
            radius = 0.12f,
            restitution = 0.8f,
        )
        assertNotNull(meshHit)
        assertEquals(RoomSurfaceKind.MESH, meshHit!!.surfaceKind)
        assertTrue(meshHit.newVel.x < -1.8f)
    }

    @Test
    fun `agent word meaning cleaner strips POS markers, brackets, and multi-glosses cleanly`() {
        assertEquals("破产的", VoiceAgentGameLogic.cleanWordMeaningFor3D("adj. 破产的，倒闭的"))
        assertEquals("引诱", VoiceAgentGameLogic.cleanWordMeaningFor3D("v. 引诱；诱惑"))
        assertEquals("税", VoiceAgentGameLogic.cleanWordMeaningFor3D("n. 税，税款；负担；vt. 对…征税"))
        assertEquals("跛行", VoiceAgentGameLogic.cleanWordMeaningFor3D("v. 〔因一腿受伤而〕跛行，一瘸一拐地走"))
        assertEquals("thunder", VoiceAgentGameLogic.resolveAgentEnemyDisplayText(WordEntry(id = "e1", word = "thunder", meaningZh = "n. (仅用) ")))
        assertEquals("学术的", VoiceAgentGameLogic.resolveAgentEnemyDisplayText(WordEntry(id = "e2", word = "academic", meaningZh = "学术的；学院的")))
    }

    @Test
    fun `voice sound trigger gate activates on normal soft mic speech while ignoring quiet floor`() {
        val gate = VoiceSoundTriggerGate()
        assertFalse(gate.onAudioFrame(0.006f, nowMs = 100L))
        assertFalse(gate.onAudioFrame(0.008f, nowMs = 132L))
        assertTrue(gate.onAudioFrame(0.014f, nowMs = 164L))
        assertTrue(gate.isFiring(nowMs = 180L))
    }

    @Test
    fun `agent aerial portal spawns first portal ahead in the sky and spreads subsequent portals across 360 degrees`() {
        val rng = Random(2026)
        val first = VoiceAgentGameLogic.pickAerialPortalSpawn(emptyList(), rng)
        assertTrue("First portal should open in front arc [-45, +45], got ${first.azimuthDeg}", first.azimuthDeg in -45f..45f)
        assertTrue("Aerial height must be above eye level, got ${first.heightOffsetM}", first.heightOffsetM in 0.18f..0.90f)
        assertTrue("Distance must be in [2.25, 3.25], got ${first.distanceM}", first.distanceM in 2.25f..3.25f)

        val second = VoiceAgentGameLogic.pickAerialPortalSpawn(listOf(first.azimuthDeg), rng)
        assertTrue(
            "Second portal should maintain >=45 deg separation from first",
            VoiceAgentGameLogic.angularDistanceDeg(first.azimuthDeg, second.azimuthDeg) >= 45f,
        )

        val third = VoiceAgentGameLogic.pickAerialPortalSpawn(listOf(first.azimuthDeg, second.azimuthDeg), rng)
        assertTrue(
            "Third portal should stay separated from both existing portals",
            VoiceAgentGameLogic.angularDistanceDeg(first.azimuthDeg, third.azimuthDeg) >= 45f &&
                VoiceAgentGameLogic.angularDistanceDeg(second.azimuthDeg, third.azimuthDeg) >= 45f,
        )
    }

    @Test
    fun `audio front end high-pass filter removes DC offset and preserves mid-band speech`() {
        val filter = AudioFrontEndFilter(cutoffHz = 80f, sampleRate = 16_000)
        // 1. Constant DC offset settles near zero
        val dc = FloatArray(3200) { 0.45f }
        filter.processInPlace(dc)
        val tailDcRms = VoiceLoudnessMapper.computeRms(dc.copyOfRange(2400, 3200))
        assertTrue("DC offset tail RMS should decay below 0.01, was $tailDcRms", tailDcRms < 0.01f)

        // 2. Mid-band 1kHz speech tone passes with minimal attenuation
        filter.reset()
        val tone = FloatArray(1600) { idx ->
            0.25f * sin(2.0 * PI * 1000.0 * idx / 16_000.0).toFloat()
        }
        val inputRms = VoiceLoudnessMapper.computeRms(tone.copyOfRange(400, 1600))
        filter.processInPlace(tone)
        val outputRms = VoiceLoudnessMapper.computeRms(tone.copyOfRange(400, 1600))
        assertTrue(
            "1kHz tone should retain >95% amplitude (in=$inputRms, out=$outputRms)",
            outputRms > inputRms * 0.95f,
        )
    }

    @Test
    fun `normalizeAsrTranscript converts ALL-CAPS Zipformer output to lowercase while preserving mixed case`() {
        assertEquals("hello world", VoiceLoudnessMapper.normalizeAsrTranscript("  HELLO WORLD! "))
        assertEquals("courage", VoiceLoudnessMapper.normalizeAsrTranscript("<|en|> COURAGE."))
        assertEquals("Hello World", VoiceLoudnessMapper.normalizeAsrTranscript("Hello World"))
        assertEquals("", VoiceLoudnessMapper.normalizeAsrTranscript("<|nospeech|> ... "))
    }

    @Test
    fun `formatHotwordsForZipformer deduplicates, uppercases, strips non-ASCII, and caps maxCount`() {
        val formatted = VoiceLoudnessMapper.formatHotwordsForZipformer(
            words = listOf("courage", "COURAGE", "  sprint! ", "你好", "ice-cream", "balloon", "orbit"),
            maxCount = 4,
        )
        assertEquals("COURAGE\nSPRINT\nICE\nCREAM", formatted)
        assertEquals("", VoiceLoudnessMapper.formatHotwordsForZipformer(listOf("123", "你好")))
    }
}
