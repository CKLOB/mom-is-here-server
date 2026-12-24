package com.cklob.momishere.domain.ai.context

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.LocalDate

/** 채팅과 통화에서 앱의 기록을 말로 묻는 설정. 개인정보 안내에 AI로 보내는 기록을 적은 뒤에 켠다. */
@ConfigurationProperties(prefix = "ai.records")
data class AiRecordsProperties(
    val enabled: Boolean = false,
)

/** 말로 물을 수 있는 앱의 기록. 설정, 계정, 동의, 연결 정보는 넣지 않는다. */
enum class RecordTopic(
    val title: String,
) {
    MY_TIP("내가 쓴 노하우"),
    SAVED_TIP("저장한 노하우"),
    GUIDE("생활 가이드"),
    BILL("고정 지출"),
    SENT_QUESTION("부모님께 보낸 질문과 답변"),
    RECEIVED_QUESTION("받은 질문"),
    SENT_POST("내가 올린 소식"),
    RECEIVED_POST("받은 소식"),
    UNREAD_NOTIFICATION("안 읽은 알림 수"),
}

/** [nameOnly]면 "넷플릭스 얼마야?"처럼 기록을 물었는지 분명하지 않다. 이름이 맞는 기록이 있을 때만 쓴다. */
data class RecordAsk(
    val topic: RecordTopic,
    val nameOnly: Boolean = false,
)

private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val TIP = words("노하우|팁|\\btips?\\b|ノウハウ|ティップ")
private val MINE =
    words(
        "(내|제|나의) ?(노하우|꿀?팁)|(올린|쓴|적은|작성한|등록한) ?(거|것|게|글|노하우|꿀?팁)|검토|검수|심사|공개|게시|숨겨|" +
            "\\bmy tips?\\b|\\bI (posted|wrote)\\b|自分の",
    )
private val SAVED = words("저장(한|해|했)|찜(한|해|했)|\\bsaved\\b|保存")
private val GUIDE = words("가이드|체크리스트|\\bguides?\\b|\\bchecklists?\\b|ガイド|チェックリスト")
private val GUIDE_STATE =
    words("내 ?(가이드|체크)|남|어디까지|했|체크(한|했|된|돼|안)|뭐(가)? ?있|목록|저장|받은|만든|몇|\\b(my|left|done)\\b|残|どこまで")
private val MAKE = words("만들|생성|추가|\\b(make|create)\\b|作って")
private val BILLS = words("고정 ?(지출|비)|공과금|납부|\\bbills?\\b|公共料金|固定費")
private val BILL_STATE = words("얼마|언제|며칠|뭐|무엇|몇|목록|알려|보여|남|나가|내야|낼|냈|있|how much|when|due|what|いくら|いつ")
private val PAY = words("얼마|언제|며칠|냈|나가|how much|\\bwhen\\b|いくら|いつ")
private val HOW_TO = words("아끼|절약|줄이|줄일|방법|어떻게|하는 법|\\b(save|reduce)\\b|節約")
private val SENT_QUESTION =
    words(
        "(보낸|했던|물어본|남긴) ?질문|질문(했|한 ?(거|것|게))|물어본 ?(거|것|게|건)|" +
            "(답변|답장|답|대답)(이|은|도|을)? ?(아직 ?)?(안 ?)?(왔|했|줬|주셨|하셨|달렸|남겼)|" +
            "(엄마|아빠|어머니|아버지|부모님)(가|이|께서)[^.?!]{0,15}뭐(래|라고)|" +
            "\\b(mom|dad|mother|father|parents?)\\b.{0,10}\\b(answer(ed)?|repl(y|ied))\\b|(母|父|お母さん|お父さん|親).{0,10}(返事|答え|回答)",
    )
private val RECEIVED_QUESTION =
    words(
        "(받은|온|들어온) ?질문|질문(이|은|도)? ?(새로 ?)?(왔|들어왔|온 ?거|받았)|" +
            "답(변|장)?(을|도)? ?(해야 ?(할|하)|할 ?질문|안 ?한|못 ?한|하지 ?않은)|\\bquestions? (for me|I (got|received))\\b|(届いた|受け取った)質問",
    )
private val POST = words("소식|\\b(posts?|updates?)\\b|近況")
private val NOT_POST = words("(좋은|나쁜|기쁜|슬픈|반가운|희|무) ?소식|소식(하|해)|소식을 ?하")
private val POST_ASK =
    words("올린|올렸|올라|공유|받은|보낸|온|왔|새|뭐|뭘|있|보여|알려|엄마|아빠|부모|가족|\\b(my|new|any|what|show|from)\\b|何|新しい|ある")
private val SENT_POST =
    words("(내가|제가|나의|내|제) ?[^.?!]{0,10}소식|보낸 ?소식|\\bmy (posts?|updates?)\\b|\\bI (posted|shared)\\b|私が|自分の")
private val BOTH_POSTS = words("주고 ?받은")
private val RECEIVED = words("받은|\\b(received|got)\\b")
private val UNREAD =
    words(
        "(안 ?읽은|못 ?본|읽지 ?않은|새|밀린|쌓인) ?알림|알림(이|은|도)? ?(새로 ?)?(왔|온 ?거|몇|얼마나|쌓였|있(어|나|니|는지|을까))|" +
            "\\b(unread|new) notifications?\\b|未読|通知.{0,4}(来|何件)",
    )

/**
 * 이번 말이 앱의 어떤 기록을 묻는지. [LifeQuestion]처럼 낱말만 본다.
 *
 * ponytail: 낱말 규칙이라 돌려 물으면 놓친다. 그러면 AI가 모르겠다고 답한다. 자주 놓치면 낱말을 더한다.
 */
fun findRecordAsks(text: String): List<RecordAsk> =
    buildList {
        fun ask(
            topic: RecordTopic,
            asked: Boolean,
        ) {
            if (asked) add(RecordAsk(topic))
        }

        val aboutTip = TIP in text
        ask(RecordTopic.MY_TIP, aboutTip && MINE in text)
        ask(RecordTopic.SAVED_TIP, aboutTip && SAVED in text)
        if (GUIDE in text && MAKE !in text) add(RecordAsk(RecordTopic.GUIDE, nameOnly = GUIDE_STATE !in text))
        if (HOW_TO !in text) {
            if (BILLS in text && BILL_STATE in text) {
                add(RecordAsk(RecordTopic.BILL))
            } else if (PAY in text) {
                add(RecordAsk(RecordTopic.BILL, nameOnly = true))
            }
        }
        ask(RecordTopic.SENT_QUESTION, SENT_QUESTION in text)
        ask(RecordTopic.RECEIVED_QUESTION, RECEIVED_QUESTION in text)
        val aboutPost = POST in text && NOT_POST !in text && POST_ASK in text
        val both = BOTH_POSTS in text
        val sent = SENT_POST in text && RECEIVED !in text
        ask(RecordTopic.SENT_POST, aboutPost && (both || sent))
        ask(RecordTopic.RECEIVED_POST, aboutPost && (both || !sent))
        ask(RecordTopic.UNREAD_NOTIFICATION, UNREAD in text)
    }

private operator fun Regex.contains(text: String): Boolean = containsMatchIn(text)

/** 기록 이름을 맞출 때 빼는 말. 기록을 물을 때 늘 나와 아무 제목하고나 맞는다. */
val RECORD_COMMON =
    words(
        "노하우|꿀?팁|(생활 ?)?가이드|체크리스트|고정 ?(지출|비)|공과금|납부일?|질문|답변|답장|대답|소식|알림|" +
            "엄마|아빠|어머니|아버지|부모님?|내가|제가|나한테|저장(한|해|했)|올린|올라온|올렸|작성한|보낸|받은|온 |물어본|공유한|" +
            "검토|검수|심사|공개|얼마|뭐라고|뭐|무슨|어떤|알려 ?줘?|보여 ?줘?|했어|했지|왔어|있어|있지|끝났어|어디까지|목록|" +
            "\\b(tips?|guides?|bills?|posts?|updates?|questions?|answers?|mom|dad|parents?|my|saved|show|what|how|much|did|do|i|me)\\b",
    )

/** 한 줄로 펴고 [maxLength]자에서 자른다. 잘랐으면 끝에 …를 붙여 뒤가 더 있다고 알린다. */
fun clip(
    text: String,
    maxLength: Int,
): String {
    val whole = toLifeText(text, Int.MAX_VALUE) ?: return ""
    val cut = toLifeText(whole, maxLength).orEmpty()
    return if (cut == whole) whole else "$cut…"
}

fun LocalDate.toLifeDate(): String = "${year}년 ${monthValue}월 ${dayOfMonth}일"
