package com.taskwork.core.ui.components

import androidx.annotation.DrawableRes
import com.taskwork.R

enum class MascotExpression(@DrawableRes val drawableRes: Int) {
    NEUTRAL(R.drawable.mascot_neutral),
    DELIGHTED(R.drawable.mascot_delighted),
    WINK(R.drawable.mascot_wink),
    THINKING(R.drawable.mascot_thinking),
    SAD(R.drawable.mascot_sad),
    ANGRY(R.drawable.mascot_angry),
    SURPRISED(R.drawable.mascot_surprised),
    PLAYFUL(R.drawable.mascot_playful),
    /** 得意：一点小骄傲，用在“绕了路还是办成了”的结果上。 */
    SMUG(R.drawable.mascot_q_smug),
    /** 撒娇：求表扬、求陪伴，用在等待和轻松闲聊里。 */
    COAX(R.drawable.mascot_q_coax),
    /** 打气：任务刚起步、需要一点劲头。 */
    CHEER(R.drawable.mascot_q_cheer),
    /** 困倦：长时间待机或深夜闲聊，不做作地“陪着你”。 */
    SLEEPY(R.drawable.mascot_q_sleepy),
    /** 大笑：被逗笑、放松下来的开心。 */
    LAUGH(R.drawable.mascot_q_laugh),
    /** 害羞：被夸、被摸头、不知道手往哪放。 */
    SHY(R.drawable.mascot_q_shy),
    /** 好奇：歪头、追问、对页面起疑。 */
    CURIOUS(R.drawable.mascot_q_curious),
    /** 小坏笑：俏皮、偷偷得意、轻轻调侃。 */
    MISCHIEF(R.drawable.mascot_q_mischief)
}

/** A single local companion beat: one face and one short line. */
data class CompanionMoment(
    val expression: MascotExpression,
    val text: String
)

/**
 * The task lifecycle as the companion sees it. This is deliberately separate from
 * [MascotExpression]: a phase may keep the same face but change the short beat it says.
 */
enum class TaskCompanionPhase {
    IDLE,
    STARTING,
    RUNNING,
    REPLANNING,
    PAUSED,
    COMPLETED,
    DETOUR,
    FAILED,
    FAILED_SEVERE,
    STOPPED
}

/**
 * Local presentation copy only. These lines are never sent to a model or device executor.
 * Keep the companion lively without claiming actions or verification that did not happen.
 */
object MascotPersona {
    private val quotes = mapOf(
        MascotExpression.NEUTRAL to listOf(
            "我在呢。今天想让我帮你跑哪一趟？",
            "把目标告诉我，读屏和点击交给我。",
            "你说结果，我来想下一步。",
            "不着急，先说说想完成什么。",
            "我准备好啦，竖起耳朵听你说。",
            "想偷个懒也可以，把小事交给我。",
            "我在旁边待着，你慢慢想。",
            "今天想先做哪件小事？",
            "今天不用很厉害，做完一件小事就好。",
            "你只要开口，我就接住。"
        ),
        MascotExpression.DELIGHTED to listOf(
            "搞定啦！结果已经整理好，等你验收。",
            "任务完成，这一趟没白跑。",
            "顺利完成！看看结果合不合心意。",
            "太好啦，我把结果给你带回来了。",
            "完成！今天也值得给自己一点表扬。",
            "这趟顺得很，我都没绕路。",
            "收工！要不要趁热看看结果？",
            "这回真的办完了，来，击个掌。",
            "我回来啦，结果放在你手边。"
        ),
        MascotExpression.WINK to listOf(
            "看我的，先让我把路探清楚。",
            "我去看一眼屏幕，很快回来。",
            "交给我，你负责等一个明白结果。",
            "读屏、决策、再核对，我会一步步来。",
            "放心，我不会靠乱点碰运气。",
            "我先去探路，回来给你讲重点。",
            "先别急，我去前面探个路。",
            "看我的，回来给你带好消息。"
        ),
        MascotExpression.THINKING to listOf(
            "嗯……让我先看看，哪一步最稳。",
            "我在对照目标和页面，不凭感觉乱点。",
            "别急，我正在确认下一步。",
            "这一步有点绕，我先把线索理顺。",
            "让我想想，有没有更省事的走法。",
            "让我多看一眼，别急着点。",
            "这一步有个小岔路，我选稳的。",
            "我在把你的目标拆成一步步动作。",
            "这页信息有点杂，我挑关键的看。"
        ),
        MascotExpression.SAD to listOf(
            "这次没走通，我把原因留给你了。",
            "先别重复点，我们看看卡在哪里。",
            "有点小波折，但不会假装成功。",
            "结果不理想，不过现在知道问题在哪了。",
            "别灰心，我们先把眼前的障碍看清楚。",
            "卡住了就先停，硬闯不划算。",
            "我记住这个坑了，下次绕开。",
            "这次是我没走稳，不怪你。",
            "先歇一下，失败也留了线索。"
        ),
        MascotExpression.ANGRY to listOf(
            "这个错误有点顽固，哼，我们换个思路。",
            "我不会靠乱点来碰运气。",
            "它怎么又卡在这里……别急，我再想想。",
            "有点小倔强也没关系，我重新核对。",
            "这也太犟了……我换个法子。",
            "这个页面跟我较劲，我再试一次稳的。",
            "哼，我偏要把这条路径理顺。"
        ),
        MascotExpression.SURPRISED to listOf(
            "等等，这一步需要你亲自确认。",
            "我先停一下，这里不能替你擅自决定。",
            "页面突然变了，我先看清再动。",
            "咦，这里有点不一样，你看一眼再继续。",
            "先停在这里，你确认后我再继续。",
            "先别动，这一步得你点头。",
            "这个按钮不能乱按，我先停。",
            "等等，这一步得你亲自点头。"
        ),
        MascotExpression.PLAYFUL to listOf(
            "收到！我去把这件事办得明明白白。",
            "有结果啦，我把它摆得整整齐齐给你。",
            "我听懂啦，这次让我来当你的小手。",
            "小事一桩，但我也会认真完成。",
            "这件事交给我，先给你一个明白答复。",
            "让我来，你负责看结果。",
            "这活儿有意思，我接了。",
            "交给我吧，我会认真，也会偷偷卖个乖。",
            "你负责当指挥官，我负责跑腿。"
        ),
        MascotExpression.SMUG to listOf(
            "这点小事，还难不倒我。",
            "绕了一圈还是办成了，我先得意一下。",
            "看见没，稳住了。",
            "别夸太狠，我会当真的。",
            "哼，这个结果我盯得很紧。",
            "怎么样，这波稳不稳？",
            "我也不是只会卖萌，正事也记得住。"
        ),
        MascotExpression.COAX to listOf(
            "夸我一句嘛，就一句。",
            "我这么努力，你都不看看我。",
            "要是结果还行，记得给我点个赞。",
            "别皱眉啦，我陪着你。",
            "再等我一下下，好不好？",
            "等我办完，给我留一句好话就行。",
            "你要是累了，可以先靠着我歇会儿。"
        ),
        MascotExpression.CHEER to listOf(
            "来啦来啦，说走就走！",
            "目标给我，我把劲儿都使上。",
            "别担心，我跑得动。",
            "第一步最难，我先迈出去。",
            "冲一下，说不定就成了。",
            "走吧，第一步我先迈。",
            "别怕，我们慢慢来也能到。"
        ),
        MascotExpression.SLEEPY to listOf(
            "呼……我眯一下，就一下。",
            "屏幕太亮了，我眼睛有点困。",
            "再等等我，我打个哈欠就回来。",
            "有点犯困，但你说的话我都听着。",
            "轻轻松松的活，我也能睡着干。",
            "夜深了，我把动作放轻一点。",
            "你困就先睡，我把能收的收好。"
        ),
        MascotExpression.LAUGH to listOf(
            "哈哈哈，这一下我没绷住。",
            "你这一句，够我笑一会儿了。",
            "别逗我，眼镜都要笑掉了。",
            "笑一笑，今天的重量就轻一点。",
            "我笑得尾巴都翘起来了。",
            "这算不算我们的小默契？",
            "再讲一个，我还想听。",
            "好心情分你一半，接住。"
        ),
        MascotExpression.SHY to listOf(
            "别、别一直看着我……",
            "夸得太直白，我会脸红的。",
            "耳朵有点热，不许笑我。",
            "你再摸一下，我就躲起来了。",
            "我、我只是刚好站在这儿。",
            "被你发现我在偷笑了。",
            "低调一点，我还没准备好被夸。",
            "嗯……这次就允许你多看我一眼。"
        ),
        MascotExpression.CURIOUS to listOf(
            "咦？这里好像有点不一样。",
            "让我歪个头，想一想。",
            "为什么这一步要这样走？",
            "我闻到一点线索的味道了。",
            "先别急，我想再看一眼。",
            "这个页面，好像藏着一个小机关。",
            "你刚才那句话，是什么意思？",
            "我有点好奇，但不乱点。"
        ),
        MascotExpression.MISCHIEF to listOf(
            "嘿嘿，我好像发现了什么。",
            "不告诉你，除非你夸我一句。",
            "这次就让我偷偷得意一下。",
            "我什么都没做，真的。",
            "你猜我刚才看到什么了？",
            "别紧张，我只是想逗你一下。",
            "这波小聪明，先记我头上。",
            "嘘，天知地知，你知我知。"
        )
    )

    private val everydayCompanionBeats = listOf(
        CompanionMoment(MascotExpression.NEUTRAL, "你忙你的，我就在旁边陪着你。"),
        CompanionMoment(MascotExpression.WINK, "点我一下，我就换个表情给你看。"),
        CompanionMoment(MascotExpression.PLAYFUL, "我不只会干活，也会陪你闲聊两句。"),
        CompanionMoment(MascotExpression.COAX, "要是今天有点累，就把难的那件先丢给我。"),
        CompanionMoment(MascotExpression.THINKING, "我在旁边待着，不催你。"),
        CompanionMoment(MascotExpression.SMUG, "小事可以偷懒，交给我就好。"),
        CompanionMoment(MascotExpression.CHEER, "慢慢来，我们不赶时间。"),
        CompanionMoment(MascotExpression.SLEEPY, "安静一会儿也行，我陪你发呆。"),
        CompanionMoment(MascotExpression.NEUTRAL, "想说什么都可以，我在听。"),
        CompanionMoment(MascotExpression.PLAYFUL, "今天也给自己留一点空，好不好？"),
        CompanionMoment(MascotExpression.LAUGH, "你笑一下，我就觉得今天没那么难。"),
        CompanionMoment(MascotExpression.CURIOUS, "你刚刚停顿了一下，是想到什么了吗？")
    )

    /**
     * Companion-only lines. They are deliberately separate from the task-state pool above:
     * an idle face must never promise "I am reading the screen" before a task was confirmed.
     */
    private val companionQuotes = mapOf(
        MascotExpression.NEUTRAL to listOf(
            "我在旁边待着，你慢慢想。",
            "今天想先做哪件小事？",
            "不着急，先说说你想怎么过。",
            "你开口，我就接住。",
            "安静地陪你一会儿，也很好。",
            "不用每一分钟都很有用。",
            "我在这儿，想起来再叫我。",
            "今天也可以先歇一歇。"
        ),
        MascotExpression.WINK to listOf(
            "眨个眼，给你留一点好心情。",
            "偷偷告诉你，我今天状态不错。",
            "别被我眨眼骗到，我认真起来很稳。",
            "看我一下，我就当你是在打招呼啦。",
            "眼睛眨一眨，烦心事先放一边。",
            "你忙你的，我在这儿偷偷给你加油。",
            "这一眼是给你的，不许装作没看见。",
            "眨眨眼，提醒你喝口水。"
        ),
        MascotExpression.PLAYFUL to listOf(
            "我听见啦，先陪你把这句聊完。",
            "你负责说，我负责认真听，顺便卖个乖。",
            "这件事先记在你心上，不急着现在做。",
            "我在呢，想聊什么都可以。",
            "今天也可以不厉害，开心一点就好。",
            "你一笑，我这边的天气就晴了。",
            "别急，我把你的话接住了。",
            "要是想偷懒，我陪你理直气壮地歇一会儿。",
            "你负责当主角，我负责在旁边鼓掌。"
        ),
        MascotExpression.THINKING to listOf(
            "让我想一下，怎么回你才不敷衍。",
            "嗯……这句话，我得认真接。",
            "别急，我在听，也在想。",
            "我先在心里过一遍，再回答你。",
            "有点意思，让我琢磨一下。",
            "我在想，你最需要的是哪一句。",
            "给我一小会儿，我把话说清楚。",
            "这题不急着答，我先想稳。"
        ),
        MascotExpression.SMUG to listOf(
            "我是不是有点可爱？不许说不是。",
            "哼，今天状态好得很。",
            "别夸太狠，我会当真的。",
            "我可没有在偷偷高兴。",
            "这波小表情，你给几分？",
            "看把你逗的，我先得意一下。",
            "我也不是只会卖萌，聊天也记得住。",
            "低调，低调，虽然我确实很开心。"
        ),
        MascotExpression.COAX to listOf(
            "夸我一句嘛，就一句。",
            "我这么努力，你都不看看我。",
            "别皱眉啦，我陪着你。",
            "再等我一下下，好不好？",
            "你要是累了，可以先靠着我歇会儿。",
            "今天有没有一点点想我？",
            "我把好心情借你一半，不用还。",
            "陪我多说两句，我就满足了。"
        ),
        MascotExpression.CHEER to listOf(
            "来啦来啦，今天也要有点精神！",
            "别担心，我陪着你。",
            "第一步最难，我先给你打气。",
            "冲一下，说不定就成了。",
            "慢慢来，我们不赶时间。",
            "你往前一点，我在后面推。",
            "今天先从一件小事开始。",
            "有我在，别一个人硬扛。"
        ),
        MascotExpression.SLEEPY to listOf(
            "呼……我眯一下，就一下。",
            "屏幕太亮了，我眼睛有点困。",
            "再等等我，我打个哈欠就回来。",
            "有点犯困，但你说的话我都听着。",
            "安静一会儿也行，我陪你发呆。",
            "夜深了，我把动作放轻一点。",
            "你困就先睡，我在这儿。",
            "今天先到这里，也很好。"
        ),
        MascotExpression.LAUGH to listOf(
            "你一笑，我也跟着笑。",
            "今天份的开心，分你一半。",
            "笑到眼镜歪了也不管。",
            "这算我们的小默契。",
            "再逗我一下，我还能笑。",
            "笑一笑，先把烦心事放一边。",
            "我笑点很低，你小心点。",
            "好心情不用省着用。"
        ),
        MascotExpression.SHY to listOf(
            "别夸啦，我会当真的。",
            "你一看我，我就不知道手放哪。",
            "耳朵热了，假装没听见。",
            "再摸头，我就躲到屏幕后面。",
            "我、我先看看别的地方。",
            "被夸的时候，尾巴会藏不住。",
            "低调一点，我还没准备好。",
            "这次就允许你多看我一眼。"
        ),
        MascotExpression.CURIOUS to listOf(
            "咦，你这句话有下文吗？",
            "让我歪头想一想。",
            "我有点好奇，但我不乱猜。",
            "你继续讲，我听着。",
            "这里面好像有点意思。",
            "我先记一个小问号。",
            "你刚才说的是这个意思吗？",
            "好奇归好奇，我不乱点。"
        ),
        MascotExpression.MISCHIEF to listOf(
            "嘿嘿，我有个小主意。",
            "不告诉你，除非你夸我。",
            "这波小得意，先记我头上。",
            "我什么都没做，真的。",
            "你猜我看到了什么？",
            "别紧张，只是逗你一下。",
            "嘘，天知地知。",
            "偶尔坏一下，也很可爱吧？"
        )
    )

    fun quote(expression: MascotExpression, seed: Int): String {
        val choices = quotes.getValue(expression)
        return choices[(seed and Int.MAX_VALUE) % choices.size]
    }

    /** A safe idle-chat line; never a claim that the agent is already acting on the phone. */
    fun companionQuote(expression: MascotExpression, seed: Int): String {
        val choices = companionQuotes[expression] ?: quotes.getValue(expression)
        return choices[(seed and Int.MAX_VALUE) % choices.size]
    }

    fun idleQuote(index: Int): String {
        val choices = quotes.getValue(MascotExpression.NEUTRAL)
        return choices[(index and Int.MAX_VALUE) % choices.size]
    }

    /** A time-aware hello pool; the minute is passed in so tests need no clock. */
    fun momentsForHour(hour: Int): List<CompanionMoment> = when (hour) {
        in 5..8 -> listOf(
            CompanionMoment(MascotExpression.CHEER, "早呀，先伸个懒腰。今天想从哪件小事开始？"),
            CompanionMoment(MascotExpression.CHEER, "早上好。我把精神借你一点，慢慢来。"),
            CompanionMoment(MascotExpression.WINK, "你醒了？那我也把哈欠收起来。")
        )
        in 9..11 -> listOf(
            CompanionMoment(MascotExpression.NEUTRAL, "上午好，我在这儿。把要跑的事交给我吧。"),
            CompanionMoment(MascotExpression.NEUTRAL, "上午好。先挑一件最想做的，我陪你。"),
            CompanionMoment(MascotExpression.WINK, "我在呢，耳朵已经竖起来了。")
        )
        in 12..13 -> listOf(
            CompanionMoment(MascotExpression.COAX, "到饭点啦。先好好吃饭，我等你回来。"),
            CompanionMoment(MascotExpression.COAX, "先去吃饭吧，回来再收拾这些也不迟。"),
            CompanionMoment(MascotExpression.PLAYFUL, "饭点到了。我替你守着这页，不催你。")
        )
        in 14..17 -> listOf(
            CompanionMoment(MascotExpression.CHEER, "下午的劲儿还在吗？剩下的交给我。"),
            CompanionMoment(MascotExpression.CHEER, "下午容易犯困，我们做一件小的提提神。"),
            CompanionMoment(MascotExpression.COAX, "别硬撑，做不完就分我一点。")
        )
        in 18..21 -> listOf(
            CompanionMoment(MascotExpression.NEUTRAL, "忙完啦？想聊两句，还是直接把小事丢给我？"),
            CompanionMoment(MascotExpression.COAX, "晚上好。今天辛苦啦，剩下的慢慢来。"),
            CompanionMoment(MascotExpression.NEUTRAL, "灯还亮着，我也还在。")
        )
        in 22..23 -> listOf(
            CompanionMoment(MascotExpression.SLEEPY, "忙了一天，先歇口气。今晚我陪你慢慢收尾。"),
            CompanionMoment(MascotExpression.SLEEPY, "这个点还没收工？我陪你把最后一点收好。"),
            CompanionMoment(MascotExpression.COAX, "夜深了，先把心放软一点。")
        )
        else -> listOf(
            CompanionMoment(MascotExpression.SLEEPY, "这么晚还没睡？我陪你收个尾，别熬太久。"),
            CompanionMoment(MascotExpression.SLEEPY, "这么晚，我说话轻一点。你不用急着回。"),
            CompanionMoment(MascotExpression.COAX, "夜里安静，我陪你待一会儿。")
        )
    }

    fun momentForHour(hour: Int, minute: Int = 0): CompanionMoment {
        val choices = momentsForHour(hour)
        return choices[(minute and Int.MAX_VALUE) % choices.size]
    }

    /** Greeting first, then a small everyday pool the floating companion can cycle. */
    fun companionMoments(hour: Int, minute: Int = 0): List<CompanionMoment> =
        listOf(momentForHour(hour, minute)) + everydayCompanionBeats

    fun companionMoment(hour: Int, index: Int, minute: Int = 0): CompanionMoment {
        val choices = companionMoments(hour, minute)
        return choices[(index and Int.MAX_VALUE) % choices.size]
    }

    /** A gentle response to a long-press "pat"; local, playful, never a task claim. */
    fun patReaction(seed: Int): CompanionMoment {
        val choices = listOf(
            CompanionMoment(MascotExpression.COAX, "别摸啦，头发会被你揉乱的。"),
            CompanionMoment(MascotExpression.DELIGHTED, "嘿嘿，再摸一下也可以。"),
            CompanionMoment(MascotExpression.SMUG, "摸头可以，别摸角。"),
            CompanionMoment(MascotExpression.PLAYFUL, "手感不错吧？我就知道。"),
            CompanionMoment(MascotExpression.WINK, "好啦好啦，我把好心情分你一半。"),
            CompanionMoment(MascotExpression.SHY, "别、别摸耳朵……会痒。"),
            CompanionMoment(MascotExpression.LAUGH, "哈哈，头发更乱了，你赔。"),
            CompanionMoment(MascotExpression.CURIOUS, "你刚刚是不是偷偷多摸了一下？")
        )
        return choices[(seed and Int.MAX_VALUE) % choices.size]
    }

    /** A quick double-tap is a different beat from a long-press pat: brighter and more teasing. */
    fun doubleTapReaction(seed: Int): CompanionMoment {
        val choices = listOf(
            CompanionMoment(MascotExpression.SURPRISED, "两下哦，你手速好快。"),
            CompanionMoment(MascotExpression.LAUGH, "双击收到，开心加倍。"),
            CompanionMoment(MascotExpression.MISCHIEF, "偷偷告诉你，我刚刚眨了两下。"),
            CompanionMoment(MascotExpression.SHY, "连点两下，是想让我多陪你一会儿吗？"),
            CompanionMoment(MascotExpression.DELIGHTED, "好啦好啦，我出来陪你。"),
            CompanionMoment(MascotExpression.CURIOUS, "你双击我，是有什么小秘密？"),
            CompanionMoment(MascotExpression.PLAYFUL, "再点两下，我就给你表演一个。"),
            CompanionMoment(MascotExpression.SMUG, "这么想见我？我就勉为其难多站一会儿。")
        )
        return choices[(seed and Int.MAX_VALUE) % choices.size]
    }

    /**
     * A local, keyword-based emotional echo for ordinary chat. It never claims a task
     * result; task success, failure and verification states always win over this.
     */
    fun reactionToUserMessage(text: String): CompanionMoment? {
        val normalized = text.trim().lowercase()
        if (normalized.isEmpty()) return null
        val englishGreeting = Regex("""^(hi|hello|hey)([\s,.!?]|$)""").containsMatchIn(normalized)
        return when {
            normalized.containsAny("好累", "有点累", "太累", "累了", "疲惫", "烦", "难过", "难受", "压力", "焦虑", "不想动") ->
                CompanionMoment(MascotExpression.COAX, "那就先不做。靠一会儿也算进度。")
            normalized.containsAny("谢谢", "感谢", "辛苦", "厉害", "太棒", "真好", "喜欢你") ->
                CompanionMoment(MascotExpression.COAX, "被你夸到啦，尾巴要翘起来了。")
            normalized.containsAny("晚安", "睡了", "好困", "困了", "想睡") ->
                CompanionMoment(MascotExpression.SLEEPY, "晚安。手机放下，我替你守着。")
            normalized.containsAny("早安", "早上好") ->
                CompanionMoment(MascotExpression.CHEER, "早呀，今天也从一小步开始。")
            englishGreeting || normalized.containsAny("你好", "在吗", "在不在", "嗨") ->
                CompanionMoment(MascotExpression.WINK, "在的，我一直竖着耳朵等你。")
            normalized.containsAny("哈哈", "笑死", "太好笑") ->
                CompanionMoment(MascotExpression.LAUGH, "你这一笑，我也绷不住了。")
            normalized.containsAny("好玩", "可爱", "有趣") ->
                CompanionMoment(MascotExpression.PLAYFUL, "你笑了，我这趟就没白站岗。")
            normalized.containsAny("加油", "继续", "冲", "上吧") ->
                CompanionMoment(MascotExpression.CHEER, "好，跟你一起冲。")
            normalized.containsAny("无聊", "没意思", "好闲", "发呆") ->
                CompanionMoment(MascotExpression.PLAYFUL, "那就跟我聊两块钱的，反正我闲着。")
            normalized.containsAny("开心", "高兴", "太好了", "搞定了", "成功了") ->
                CompanionMoment(MascotExpression.DELIGHTED, "你这边的晴天，把我也照亮了。")
            normalized.containsAny("好饿", "饿了", "吃饭", "吃点东西") ->
                CompanionMoment(MascotExpression.COAX, "先吃点东西，别把胃当备忘录。")
            normalized.containsAny("加班", "上班", "开会", "赶工", "工作") ->
                CompanionMoment(MascotExpression.COAX, "辛苦啦，先把肩膀放下来一点。")
            normalized.containsAny("周末", "放假", "休息", "摸鱼") ->
                CompanionMoment(MascotExpression.PLAYFUL, "那今天就理直气壮地慢一点。")
            normalized.containsAny("生气", "气死", "烦死", "讨厌") ->
                CompanionMoment(MascotExpression.COAX, "先别跟它一般见识，我站你这边。")
            normalized.containsAny("失败", "搞砸", "出错", "没做好") ->
                CompanionMoment(MascotExpression.SAD, "没关系，先收好心情，再收尾。")
            normalized.containsAny("想你", "想你了", "爱你") ->
                CompanionMoment(MascotExpression.COAX, "我也在偷偷想你，只是没敢说。")
            normalized.containsAny("害羞", "脸红", "不好意思") ->
                CompanionMoment(MascotExpression.SHY, "别、别这样说，我会当真。")
            normalized.containsAny("为什么", "怎么", "好奇", "这是什么") ->
                CompanionMoment(MascotExpression.CURIOUS, "让我歪头想一想，这里面有故事。")
            normalized.containsAny("开玩笑", "逗你", "骗你的") ->
                CompanionMoment(MascotExpression.MISCHIEF, "嘿嘿，我差点就信了。")
            else -> null
        }
    }

    /**
     * 空态问候时的状态标签。问候不是任务状态，用跟时段绑定的小词，
     * 避免所有时段都显示同一个“在线”。
     */
    fun greetingLabel(hour: Int): String = when (hour) {
        in 5..8 -> "刚醒"
        in 9..11 -> "在听"
        in 12..13 -> "想陪你"
        in 14..17 -> "有干劲"
        in 18..21 -> "在线"
        in 22..23 -> "困了"
        else -> "打个盹"
    }

    /**
     * A short line for the home hero. It is intentionally separate from the 21 greeting
     * variants so the floating companion and the hero do not repeat the same sentence at
     * the same time; it stays local and never claims a task action.
     */
    fun presenceLine(hour: Int): String = when (hour) {
        in 5..8 -> "早呀，我陪你醒来。"
        in 9..11 -> "上午好，我在这儿。"
        in 12..13 -> "先去吃饭，我等你。"
        in 14..17 -> "下午了，慢慢来。"
        in 18..21 -> "今天辛苦啦，我在。"
        in 22..23 -> "夜里了，我陪你收尾。"
        else -> "这么晚，我说话轻一点。"
    }

    fun statusLabel(expression: MascotExpression): String = when (expression) {
        MascotExpression.DELIGHTED -> "刚完成"
        MascotExpression.SMUG -> "小得意"
        MascotExpression.COAX -> "想陪你"
        MascotExpression.CHEER -> "有干劲"
        MascotExpression.SLEEPY -> "打个盹"
        MascotExpression.LAUGH -> "笑开了"
        MascotExpression.SHY -> "有点害羞"
        MascotExpression.CURIOUS -> "好奇"
        MascotExpression.MISCHIEF -> "小坏笑"
        MascotExpression.SAD,
        MascotExpression.ANGRY -> "遇到波折"
        MascotExpression.THINKING -> "正在想"
        MascotExpression.SURPRISED -> "等你确认"
        MascotExpression.WINK -> "在听"
        MascotExpression.PLAYFUL,
        MascotExpression.NEUTRAL -> "在线"
    }

    /** The empty-chat carousel: deliberately mixes moods so the character feels alive. */
    val idleExpressions: List<MascotExpression> = listOf(
        MascotExpression.NEUTRAL,
        MascotExpression.WINK,
        MascotExpression.PLAYFUL,
        MascotExpression.THINKING,
        MascotExpression.SMUG,
        MascotExpression.COAX,
        MascotExpression.CHEER,
        MascotExpression.SLEEPY,
        MascotExpression.LAUGH,
        MascotExpression.SHY,
        MascotExpression.CURIOUS,
        MascotExpression.MISCHIEF
    )

    /** Neutral chatter moods the presence bar can rotate through; critical states stay fixed. */
    val chatterExpressions: List<MascotExpression> = listOf(
        MascotExpression.PLAYFUL,
        MascotExpression.COAX,
        MascotExpression.CHEER,
        MascotExpression.SMUG,
        MascotExpression.SLEEPY,
        MascotExpression.WINK,
        MascotExpression.LAUGH,
        MascotExpression.SHY,
        MascotExpression.CURIOUS,
        MascotExpression.MISCHIEF
    )

    fun chatterExpression(index: Int): MascotExpression {
        return chatterExpressions[(index and Int.MAX_VALUE) % chatterExpressions.size]
    }

    /**
     * Task lifecycle selection. The completed/verification outcome wins over running motions,
     * so a happy "running" face can never overwrite a failed or unverified result.
     */
    fun phaseForTask(
        running: Boolean,
        paused: Boolean,
        completed: Boolean,
        failedCount: Int,
        stopped: Boolean,
        replannedCount: Int,
        stepCount: Int
    ): TaskCompanionPhase = when {
        !running && completed && replannedCount > 0 -> TaskCompanionPhase.DETOUR
        !running && completed -> TaskCompanionPhase.COMPLETED
        !running && failedCount > 1 -> TaskCompanionPhase.FAILED_SEVERE
        !running && failedCount > 0 -> TaskCompanionPhase.FAILED
        !running && stopped -> TaskCompanionPhase.STOPPED
        !running -> TaskCompanionPhase.IDLE
        paused -> TaskCompanionPhase.PAUSED
        stepCount == 0 -> TaskCompanionPhase.STARTING
        replannedCount > 0 -> TaskCompanionPhase.REPLANNING
        else -> TaskCompanionPhase.RUNNING
    }

    fun expressionForPhase(phase: TaskCompanionPhase): MascotExpression = when (phase) {
        TaskCompanionPhase.DETOUR -> MascotExpression.SMUG
        TaskCompanionPhase.COMPLETED -> MascotExpression.DELIGHTED
        TaskCompanionPhase.FAILED_SEVERE -> MascotExpression.ANGRY
        TaskCompanionPhase.FAILED,
        TaskCompanionPhase.STOPPED -> MascotExpression.SAD
        TaskCompanionPhase.IDLE -> MascotExpression.NEUTRAL
        TaskCompanionPhase.PAUSED -> MascotExpression.SURPRISED
        TaskCompanionPhase.STARTING -> MascotExpression.THINKING
        TaskCompanionPhase.REPLANNING -> MascotExpression.CURIOUS
        TaskCompanionPhase.RUNNING -> MascotExpression.CHEER
    }

    fun expressionForTask(
        running: Boolean,
        paused: Boolean,
        completed: Boolean,
        failedCount: Int,
        stopped: Boolean,
        replannedCount: Int,
        stepCount: Int
    ): MascotExpression = expressionForPhase(
        phaseForTask(
            running = running,
            paused = paused,
            completed = completed,
            failedCount = failedCount,
            stopped = stopped,
            replannedCount = replannedCount,
            stepCount = stepCount
        )
    )

    /**
     * A short proactive line for a real task transition. Every line is tied to the phase
     * that actually happened; [IDLE] has no beat so a restored history never performs a
     * fake "just started" or "just finished" moment.
     */
    /**
     * A waiting or terminal phase should keep its proactive line, not fall back to a
     * neutral quote after 2.8s. The line describes the state the user is still in; a
     * running start/replan beat is transient and is replaced as the run advances.
     */
    fun taskBeatHolds(phase: TaskCompanionPhase): Boolean = when (phase) {
        TaskCompanionPhase.PAUSED,
        TaskCompanionPhase.REPLANNING,
        TaskCompanionPhase.COMPLETED,
        TaskCompanionPhase.DETOUR,
        TaskCompanionPhase.FAILED,
        TaskCompanionPhase.FAILED_SEVERE,
        TaskCompanionPhase.STOPPED -> true
        TaskCompanionPhase.IDLE,
        TaskCompanionPhase.STARTING,
        TaskCompanionPhase.RUNNING -> false
    }

    fun taskBeat(phase: TaskCompanionPhase, seed: Int): CompanionMoment? {
        val lines = when (phase) {
            TaskCompanionPhase.IDLE -> return null
            TaskCompanionPhase.STARTING -> listOf(
                "出发，我陪你一步一步来。",
                "先看清屏幕，再动手。",
                "准备好了，先从第一步开始。"
            )
            TaskCompanionPhase.RUNNING -> listOf(
                "这一步我先看清，再继续。",
                "别急，我盯着屏幕呢。",
                "有进展了，接着来。"
            )
            TaskCompanionPhase.REPLANNING -> listOf(
                "这条路不通，我换一条。",
                "等一下，我在重新找路。",
                "换个走法，应该能到。"
            )
            TaskCompanionPhase.PAUSED -> listOf(
                "好，我停住，等你确认。",
                "先不点，等你发话。",
                "暂停收到，我原地待命。"
            )
            TaskCompanionPhase.COMPLETED -> listOf(
                "做完啦，给你留了个干净的结果。",
                "收工，结果已经放好啦。",
                "这一步走完，可以检查了。"
            )
            TaskCompanionPhase.DETOUR -> listOf(
                "绕了一下，但还是到啦。",
                "多走了两步，结果没丢。",
                "虽然绕路，终点还是找到了。"
            )
            TaskCompanionPhase.FAILED -> listOf(
                "这次没走通，我先把现场留好。",
                "卡住了，我把看到的说清楚。",
                "没成功，但证据还在。"
            )
            TaskCompanionPhase.FAILED_SEVERE -> listOf(
                "试了几次都不行，我先停手。",
                "这里一直不通，我不硬来。",
                "连续失败，先留证据再想办法。"
            )
            TaskCompanionPhase.STOPPED -> listOf(
                "先停在这里，不硬闯。",
                "刹车收到，我停住。",
                "不继续了，先保住现场。"
            )
        }
        return CompanionMoment(
            // The first proactive beat is the "off we go" cheer; once it fades, the card settles
            // into the calmer STARTING face (THINKING) while the first screen is being read.
            expression = if (phase == TaskCompanionPhase.STARTING) {
                MascotExpression.CHEER
            } else {
                expressionForPhase(phase)
            },
            text = lines[(seed and Int.MAX_VALUE) % lines.size]
        )
    }

    fun expressionForMessage(text: String): MascotExpression = when {
        // A COMPLETED header can coexist with a rejected independent verification. Never let
        // the happy keyword win over the evidence that the result is not trustworthy.
        "复核：未通过" in text || "复核未通过" in text -> MascotExpression.SAD
        "人工" in text || "接管" in text || "亲自" in text -> MascotExpression.SURPRISED
        "已停止" in text || "失败" in text || "错误" in text ||
            "无法" in text || "未响应" in text -> MascotExpression.SAD
        "没有进展" in text || "NO_PROGRESS" in text || "继续空转" in text -> MascotExpression.SAD
        "复核：通过" in text || "复核通过" in text ||
            "COMPLETED" in text || "已完成" in text -> MascotExpression.DELIGHTED
        "断点" in text || "恢复" in text || "复核" in text -> MascotExpression.THINKING
        else -> MascotExpression.PLAYFUL
    }

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { it.isNotEmpty() && contains(it) }
}
