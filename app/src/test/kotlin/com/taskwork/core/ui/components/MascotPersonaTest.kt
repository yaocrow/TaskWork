package com.taskwork.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotPersonaTest {
    @Test
    fun `idle carousel mixes several moods so the companion feels alive`() {
        val idle = MascotPersona.idleExpressions
        assertEquals(idle.size, idle.toSet().size)
        assertTrue(idle.size >= 6)
        listOf(
            MascotExpression.SMUG,
            MascotExpression.COAX,
            MascotExpression.CHEER,
            MascotExpression.SLEEPY,
            MascotExpression.LAUGH,
            MascotExpression.SHY,
            MascotExpression.CURIOUS,
            MascotExpression.MISCHIEF
        ).forEach { expression ->
            assertTrue("idle carousel should include ${expression.name}", expression in idle)
        }
    }

    @Test
    fun `every expression has several distinct quotes`() {
        MascotExpression.entries.forEach { expression ->
            val quotes = (0 until 4).map { seed -> MascotPersona.quote(expression, seed) }.toSet()
            assertTrue("${expression.name} needs varied companion copy", quotes.size >= 3)
        }
    }

    @Test
    fun `every expression has stable non blank quotes`() {
        MascotExpression.entries.forEach { expression ->
            val first = MascotPersona.quote(expression, 0)
            assertTrue(first.isNotBlank())
            assertEquals(first, MascotPersona.quote(expression, 0))
        }
    }

    @Test
    fun `negative quote seed does not crash`() {
        assertTrue(MascotPersona.quote(MascotExpression.WINK, Int.MIN_VALUE).isNotBlank())
        assertTrue(MascotPersona.idleQuote(Int.MIN_VALUE).isNotBlank())
    }

    @Test
    fun `message outcome selects matching expression`() {
        assertEquals(
            MascotExpression.DELIGHTED,
            MascotPersona.expressionForMessage("【手机任务】已完成（COMPLETED）")
        )
        assertEquals(
            MascotExpression.SAD,
            MascotPersona.expressionForMessage("【手机任务】已停止（DEVICE_ERROR）")
        )
        assertEquals(
            MascotExpression.THINKING,
            MascotPersona.expressionForMessage("已找到断点，等待独立复核")
        )
        assertEquals(
            MascotExpression.SURPRISED,
            MascotPersona.expressionForMessage("这里需要人工接管")
        )
        assertEquals(
            MascotExpression.PLAYFUL,
            MascotPersona.expressionForMessage("这是普通聊天回答")
        )
    }

    @Test
    fun `rejected verification never selects a happy expression`() {
        assertEquals(
            MascotExpression.SAD,
            MascotPersona.expressionForMessage(
                "【手机任务】已完成（COMPLETED）\n完成复核：未通过 · 页面证据不足"
            )
        )
    }

    @Test
    fun `approved verification keeps delighted expression`() {
        assertEquals(
            MascotExpression.DELIGHTED,
            MascotPersona.expressionForMessage(
                "【手机任务】已完成（COMPLETED）\n完成复核：通过 · 页面一致"
            )
        )
    }

    @Test
    fun `chatter rotation visits the four new moods`() {
        val moods = (0 until MascotPersona.chatterExpressions.size)
            .map { MascotPersona.chatterExpression(it) }
            .toSet()
        assertTrue(MascotPersona.chatterExpressions.size >= 4)
        listOf(
            MascotExpression.SMUG,
            MascotExpression.COAX,
            MascotExpression.CHEER,
            MascotExpression.SLEEPY,
            MascotExpression.LAUGH,
            MascotExpression.SHY,
            MascotExpression.CURIOUS,
            MascotExpression.MISCHIEF
        ).forEach { expression ->
            assertTrue("chatter rotation should visit ${expression.name}", expression in moods)
        }
        // Wrapping around must stay inside the same set, never fall back to a failure face.
        val wrapped = MascotPersona.chatterExpression(MascotPersona.chatterExpressions.size)
        assertTrue(wrapped in MascotPersona.chatterExpressions)
    }

    @Test
    fun `time aware greeting keeps a distinct voice across the day`() {
        assertEquals(MascotExpression.CHEER, MascotPersona.momentForHour(7).expression)
        assertEquals(MascotExpression.NEUTRAL, MascotPersona.momentForHour(20).expression)
        assertEquals(MascotExpression.SLEEPY, MascotPersona.momentForHour(23).expression)
        assertEquals(MascotExpression.SLEEPY, MascotPersona.momentForHour(2).expression)
        (0..23).forEach { hour ->
            val moment = MascotPersona.momentForHour(hour)
            assertTrue("hour $hour needs a line", moment.text.isNotBlank())
        }
    }

    @Test
    fun `greetings vary within the same time window`() {
        (0..23).forEach { hour ->
            val variants = (0..2).map { minute -> MascotPersona.momentForHour(hour, minute) }
            assertEquals("hour $hour should have three hello variants", 3, variants.map { it.text }.toSet().size)
            variants.forEach { assertTrue(it.text.isNotBlank()) }
        }
    }

    @Test
    fun `pat reaction stays playful and local`() {
        val pats = (0 until 8).map { MascotPersona.patReaction(it) }
        assertEquals("pat reactions should rotate", 8, pats.map { it.text }.toSet().size)
        val forbidden = listOf("完成", "复核", "步骤", "正在", "已经", "我去", "盯着")
        pats.forEach { pat ->
            forbidden.forEach { claim ->
                assertTrue("pat line '${pat.text}' must not claim '$claim'", !pat.text.contains(claim))
            }
        }
    }

    @Test
    fun `double tap reaction is a separate playful beat`() {
        val taps = (0 until 8).map { MascotPersona.doubleTapReaction(it) }
        assertEquals("double-tap reactions should rotate", 8, taps.map { it.text }.toSet().size)
        assertTrue(taps.map { it.expression }.toSet().size >= 6)
        val forbidden = listOf("完成", "复核", "步骤", "正在", "已经", "我去", "盯着")
        taps.forEach { tap ->
            forbidden.forEach { claim ->
                assertTrue(
                    "double-tap line '${tap.text}' must not claim '$claim'",
                    !tap.text.contains(claim)
                )
            }
        }
    }

    @Test
    fun `task state keeps outcome precedence and lively running faces`() {
        // A successful detour is proud, not the same as a clean success.
        assertEquals(
            MascotExpression.SMUG,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = true, failedCount = 1,
                stopped = false, replannedCount = 1, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.DELIGHTED,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = true, failedCount = 0,
                stopped = false, replannedCount = 0, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.ANGRY,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = false, failedCount = 2,
                stopped = false, replannedCount = 0, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.SAD,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = false, failedCount = 1,
                stopped = false, replannedCount = 0, stepCount = 3
            )
        )
        // A brake with no failed step still reads as a serious, non-happy stop.
        assertEquals(
            MascotExpression.SAD,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = false, failedCount = 0,
                stopped = true, replannedCount = 0, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.NEUTRAL,
            MascotPersona.expressionForTask(
                running = false, paused = false, completed = false, failedCount = 0,
                stopped = false, replannedCount = 0, stepCount = 0
            )
        )
        assertEquals(
            MascotExpression.SURPRISED,
            MascotPersona.expressionForTask(
                running = true, paused = true, completed = false, failedCount = 0,
                stopped = false, replannedCount = 0, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.THINKING,
            MascotPersona.expressionForTask(
                running = true, paused = false, completed = false, failedCount = 0,
                stopped = false, replannedCount = 0, stepCount = 0
            )
        )
        // A running task that changed course gets a curious face; a normal run gets momentum.
        assertEquals(
            MascotExpression.CURIOUS,
            MascotPersona.expressionForTask(
                running = true, paused = false, completed = false, failedCount = 0,
                stopped = false, replannedCount = 1, stepCount = 3
            )
        )
        assertEquals(
            MascotExpression.CHEER,
            MascotPersona.expressionForTask(
                running = true, paused = false, completed = false, failedCount = 0,
                stopped = false, replannedCount = 0, stepCount = 3
            )
        )
    }

    @Test
    fun `home presence line follows the time window and stays local`() {
        val lines = (0..23).map { MascotPersona.presenceLine(it) }
        assertEquals("seven time windows should produce seven distinct presence lines", 7, lines.toSet().size)
        val forbidden = listOf("完成", "复核", "步骤", "正在", "已经", "我去", "盯着")
        lines.forEach { line ->
            assertTrue("presence line should not be blank", line.isNotBlank())
            assertTrue("presence line should stay short", line.length <= 24)
            forbidden.forEach { claim ->
                assertTrue("presence line '$line' must not claim '$claim'", !line.contains(claim))
            }
        }
    }

    @Test
    fun `floating companion pool stays varied and wraps safely`() {
        val moments = MascotPersona.companionMoments(16)
        assertTrue(moments.size >= 9)
        assertEquals(moments.size, moments.map { it.text }.toSet().size)
        assertTrue(moments.map { it.expression }.toSet().size >= 5)
        val forbidden = listOf("完成", "复核", "步骤", "正在", "已经", "我去", "盯着")
        moments.forEach { moment ->
            forbidden.forEach { claim ->
                assertTrue(
                    "floating line '${moment.text}' must not claim '$claim'",
                    !moment.text.contains(claim)
                )
            }
        }
        val first = MascotPersona.companionMoment(16, 0)
        assertEquals(moments.first(), first)
        assertTrue(MascotPersona.companionMoment(16, Int.MIN_VALUE).text.isNotBlank())
    }

    @Test
    fun `local emotional echo reacts without inventing a task result`() {
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("谢谢你，太棒了")?.expression
        )
        assertEquals(
            MascotExpression.WINK,
            MascotPersona.reactionToUserMessage("在吗")?.expression
        )
        assertEquals(
            MascotExpression.SLEEPY,
            MascotPersona.reactionToUserMessage("晚安，好困")?.expression
        )
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("今天有点累")?.expression
        )
        assertEquals(
            MascotExpression.CHEER,
            MascotPersona.reactionToUserMessage("继续加油")?.expression
        )
        assertEquals(
            MascotExpression.PLAYFUL,
            MascotPersona.reactionToUserMessage("好无聊")?.expression
        )
        assertEquals(
            MascotExpression.DELIGHTED,
            MascotPersona.reactionToUserMessage("今天好开心")?.expression
        )
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("好饿")?.expression
        )
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("还在加班")?.expression
        )
        assertEquals(
            MascotExpression.PLAYFUL,
            MascotPersona.reactionToUserMessage("终于放假了")?.expression
        )
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("气死我了")?.expression
        )
        assertEquals(
            MascotExpression.SAD,
            MascotPersona.reactionToUserMessage("搞砸了")?.expression
        )
        assertEquals(
            MascotExpression.COAX,
            MascotPersona.reactionToUserMessage("想你了")?.expression
        )
        assertEquals(
            MascotExpression.LAUGH,
            MascotPersona.reactionToUserMessage("哈哈哈")?.expression
        )
        assertEquals(
            MascotExpression.SHY,
            MascotPersona.reactionToUserMessage("我有点害羞")?.expression
        )
        assertEquals(
            MascotExpression.CURIOUS,
            MascotPersona.reactionToUserMessage("为什么会这样")?.expression
        )
        assertEquals(
            MascotExpression.MISCHIEF,
            MascotPersona.reactionToUserMessage("开玩笑的")?.expression
        )
        assertEquals(null, MascotPersona.reactionToUserMessage("今天天气不错"))
        assertEquals(null, MascotPersona.reactionToUserMessage("   "))
    }

    @Test
    fun `task phase keeps detour severe failure and brake distinct`() {
        assertEquals(
            TaskCompanionPhase.DETOUR,
            MascotPersona.phaseForTask(false, false, true, 1, false, 1, 3)
        )
        assertEquals(
            TaskCompanionPhase.COMPLETED,
            MascotPersona.phaseForTask(false, false, true, 0, false, 0, 3)
        )
        assertEquals(
            TaskCompanionPhase.FAILED_SEVERE,
            MascotPersona.phaseForTask(false, false, false, 2, false, 0, 3)
        )
        assertEquals(
            TaskCompanionPhase.FAILED,
            MascotPersona.phaseForTask(false, false, false, 1, false, 0, 3)
        )
        assertEquals(
            TaskCompanionPhase.STOPPED,
            MascotPersona.phaseForTask(false, false, false, 0, true, 0, 3)
        )
        assertEquals(
            TaskCompanionPhase.IDLE,
            MascotPersona.phaseForTask(false, false, false, 0, false, 0, 0)
        )
        assertEquals(
            TaskCompanionPhase.PAUSED,
            MascotPersona.phaseForTask(true, true, false, 0, false, 0, 3)
        )
        assertEquals(
            TaskCompanionPhase.STARTING,
            MascotPersona.phaseForTask(true, false, false, 0, false, 0, 0)
        )
        assertEquals(
            TaskCompanionPhase.REPLANNING,
            MascotPersona.phaseForTask(true, false, false, 0, false, 1, 3)
        )
        assertEquals(
            TaskCompanionPhase.RUNNING,
            MascotPersona.phaseForTask(true, false, false, 0, false, 0, 3)
        )
    }

    @Test
    fun `task beat speaks only for a real phase`() {
        val phases = listOf(
            TaskCompanionPhase.STARTING,
            TaskCompanionPhase.RUNNING,
            TaskCompanionPhase.REPLANNING,
            TaskCompanionPhase.PAUSED,
            TaskCompanionPhase.COMPLETED,
            TaskCompanionPhase.DETOUR,
            TaskCompanionPhase.FAILED,
            TaskCompanionPhase.FAILED_SEVERE,
            TaskCompanionPhase.STOPPED
        )
        val beats = phases.map { MascotPersona.taskBeat(it, 0) }
        assertTrue(beats.all { it != null })
        assertEquals("each phase should have its own beat", 9, beats.map { it!!.text }.toSet().size)
        assertEquals(MascotExpression.CHEER, MascotPersona.taskBeat(TaskCompanionPhase.STARTING, 0)!!.expression)
        assertEquals(MascotExpression.SMUG, MascotPersona.taskBeat(TaskCompanionPhase.DETOUR, 0)!!.expression)
        assertEquals(MascotExpression.ANGRY, MascotPersona.taskBeat(TaskCompanionPhase.FAILED_SEVERE, 0)!!.expression)
        assertEquals(MascotExpression.SAD, MascotPersona.taskBeat(TaskCompanionPhase.STOPPED, 0)!!.expression)
        assertEquals(
            "completed beat should rotate",
            3,
            (0..2).map { MascotPersona.taskBeat(TaskCompanionPhase.COMPLETED, it)!!.text }.toSet().size
        )
        assertNull(MascotPersona.taskBeat(TaskCompanionPhase.IDLE, 0))
    }

    @Test
    fun `waiting and terminal task beats hold instead of decaying`() {
        listOf(
            TaskCompanionPhase.PAUSED,
            TaskCompanionPhase.REPLANNING,
            TaskCompanionPhase.COMPLETED,
            TaskCompanionPhase.DETOUR,
            TaskCompanionPhase.FAILED,
            TaskCompanionPhase.FAILED_SEVERE,
            TaskCompanionPhase.STOPPED
        ).forEach { phase ->
            assertTrue("${phase.name} should keep its line", MascotPersona.taskBeatHolds(phase))
        }
        listOf(
            TaskCompanionPhase.IDLE,
            TaskCompanionPhase.STARTING,
            TaskCompanionPhase.RUNNING
        ).forEach { phase ->
            assertFalse("${phase.name} should stay transient", MascotPersona.taskBeatHolds(phase))
        }
    }

    @Test
    fun `every expression has a human readable status label`() {
        MascotExpression.entries.forEach { expression ->
            assertTrue(MascotPersona.statusLabel(expression).isNotBlank())
        }
    }

    @Test
    fun `greeting label follows the hour instead of staying online`() {
        assertEquals("刚醒", MascotPersona.greetingLabel(6))
        assertEquals("在听", MascotPersona.greetingLabel(10))
        assertEquals("想陪你", MascotPersona.greetingLabel(12))
        assertEquals("有干劲", MascotPersona.greetingLabel(15))
        assertEquals("在线", MascotPersona.greetingLabel(19))
        assertEquals("困了", MascotPersona.greetingLabel(23))
        assertEquals("打个盹", MascotPersona.greetingLabel(2))
    }

    @Test
    fun `idle companion copy never claims a task action`() {
        val forbidden = listOf("完成", "复核", "步骤", "正在", "已经", "我去")
        MascotPersona.idleExpressions.forEach { expression ->
            val lines = (0 until 4).map { seed ->
                MascotPersona.companionQuote(expression, seed)
            }
            assertEquals("${expression.name} should rotate distinct idle lines", 4, lines.toSet().size)
            lines.forEach { line ->
                assertTrue("blank idle line for ${expression.name}", line.isNotBlank())
                forbidden.forEach { claim ->
                    assertTrue(
                        "idle line '$line' must not claim '$claim'",
                        !line.contains(claim)
                    )
                }
            }
        }
    }
}
