package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.client.models.InterviewTurn
import com.cklob.momishere.global.ai.client.models.ParentProfile
import com.cklob.momishere.global.ai.client.models.ParentProfileItem
import com.cklob.momishere.global.ai.client.models.ProfileDraft
import com.cklob.momishere.global.ai.client.models.ProfileItem
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

enum class CloneAction(
    val allowedFrom: Set<CloneStatus>,
    val to: CloneStatus,
) {
    CONSENT(setOf(CloneStatus.INVITED), CloneStatus.CONSENTED),

    // 검토 중에 답변을 고치면 초안을 다시 만들어야 하므로 인터뷰로 돌아간다.
    ANSWER(
        setOf(CloneStatus.CONSENTED, CloneStatus.INTERVIEWING, CloneStatus.REVIEWING, CloneStatus.ACTIVE),
        CloneStatus.INTERVIEWING,
    ),
    GENERATE_PROFILE(setOf(CloneStatus.INTERVIEWING, CloneStatus.REVIEWING, CloneStatus.ACTIVE), CloneStatus.REVIEWING),
    APPROVE(setOf(CloneStatus.REVIEWING, CloneStatus.ACTIVE), CloneStatus.ACTIVE),
    RELEASE(CloneStatus.entries.toSet() - CloneStatus.RELEASED, CloneStatus.RELEASED),
}

/** 활성 클론은 답변을 더하고 검토하는 동안에도 활성 상태로 남는다. 해제할 때만 벗어난다. */
fun nextStatus(
    current: CloneStatus,
    action: CloneAction,
): CloneStatus {
    if (current !in action.allowedFrom) {
        throw ExpectedException("클론이 ${current.name} 단계라 이 작업을 할 수 없습니다.", HttpStatus.CONFLICT)
    }
    return if (current == CloneStatus.ACTIVE && action != CloneAction.RELEASE) current else action.to
}

data class InterviewQuestion(
    val no: Int,
    val category: ProfileCategory,
    val text: String,
)

// ponytail: AI 인터뷰 질문은 고정 목록이다. 답변에 따른 꼬리 질문이 필요해지면 LLM으로 만든다.
val INTERVIEW_QUESTIONS =
    listOf(
        InterviewQuestion(1, ProfileCategory.LIFESTYLE, "집안일(빨래, 청소, 정리)을 할 때 꼭 지키는 방법이 있나요?"),
        InterviewQuestion(2, ProfileCategory.LIFESTYLE, "장보기나 식사를 챙길 때 어떤 원칙이 있나요?"),
        InterviewQuestion(3, ProfileCategory.ADVICE, "자녀가 혼자 살면서 꼭 알았으면 하는 생활 지식은 무엇인가요?"),
        InterviewQuestion(4, ProfileCategory.ADVICE, "자녀가 아프거나 힘들 때 해 주고 싶은 조언은 무엇인가요?"),
        InterviewQuestion(5, ProfileCategory.EXPRESSION, "자녀에게 자주 하는 말이나 잔소리가 있나요?"),
        InterviewQuestion(6, ProfileCategory.EXPRESSION, "자녀를 칭찬하거나 응원할 때 어떻게 말하나요?"),
        // 말투는 설명보다 실제로 하는 말에서 드러나므로 상황을 주고 그대로 적게 한다.
        InterviewQuestion(7, ProfileCategory.EXPRESSION, "자녀를 평소에 어떻게 부르나요? 전화를 받을 때와 끊을 때 하는 말도 그대로 적어 주세요."),
        InterviewQuestion(8, ProfileCategory.EXPRESSION, "자녀가 밥을 안 먹었다고 하면 뭐라고 하나요? 평소 말투 그대로 적어 주세요."),
        InterviewQuestion(9, ProfileCategory.EXPRESSION, "자녀가 힘들다고 전화하면 뭐라고 하나요? 평소 말투 그대로 적어 주세요."),
        InterviewQuestion(10, ProfileCategory.EXPRESSION, "자녀가 할 일을 깜빡했을 때 뭐라고 하나요? 평소 말투 그대로 적어 주세요."),
    )

fun findInterviewQuestion(no: Int): InterviewQuestion =
    INTERVIEW_QUESTIONS.find { it.no == no } ?: throw ExpectedException("존재하지 않는 인터뷰 질문입니다.", HttpStatus.NOT_FOUND)

/** 승인된 프로필 항목을 AI 서비스 `ParentProfile`로 바꾼다. 항목 `quotes`에는 부모 답변 원문 인용만 담는다. 항목이 없으면 null이다. */
fun buildParentProfile(
    label: ParentLabel,
    items: List<CloneProfileItem>,
): ParentProfile? {
    if (items.isEmpty()) return null

    fun pick(category: ProfileCategory) =
        items
            .filter { it.category == category }
            .map { ParentProfileItem(id = it.id.toString(), text = it.summary, quotes = listOf(it.quote)) }
    return ParentProfile(
        label = if (label == ParentLabel.MOM) ParentProfile.Label.엄마 else ParentProfile.Label.아빠,
        lifestyleTips = pick(ProfileCategory.LIFESTYLE),
        advice = pick(ProfileCategory.ADVICE),
        expressionTraits = pick(ProfileCategory.EXPRESSION),
    )
}

fun toInterviewTurns(answers: List<CloneInterviewAnswer>): List<InterviewTurn> =
    answers.map {
        InterviewTurn(question = it.question, answer = it.answer)
    }

// ponytail: 한 항목의 인용이 여럿이어도 첫 번째 근거 인용 하나만 남긴다. 프로필 항목이 인용 하나만 담는다.

/**
 * AI 서비스 프로필 초안을 항목 후보로 바꾼다. 항목마다 부모 답변에 그대로 있는 첫 인용을 쓰고, 그 답변의 번호를 붙인다.
 * 어느 답변에도 없는 인용만 있는 항목은 버린다.
 */
fun toDraftItems(
    draft: ProfileDraft,
    answers: List<CloneInterviewAnswer>,
): List<DraftProfileItem> {
    fun of(
        category: ProfileCategory,
        items: List<ProfileItem>,
    ) = items.mapNotNull { item ->
        item.quotes.firstNotNullOfOrNull { quote ->
            val trimmed = quote.trim()
            answers.find { it.answer.contains(trimmed) }?.takeIf { trimmed.isNotEmpty() }?.let {
                DraftProfileItem(category = category, summary = item.text, quote = trimmed, questionNo = it.questionNo)
            }
        }
    }
    return of(ProfileCategory.LIFESTYLE, draft.lifestyleTips) + of(ProfileCategory.ADVICE, draft.advice) +
        of(ProfileCategory.EXPRESSION, draft.expressionTraits)
}

/** 인터뷰 답변에서 뽑은 프로필 항목 후보. 아직 부모 답변과 대조하지 않았다. */
data class DraftProfileItem(
    val category: ProfileCategory,
    val summary: String,
    val quote: String,
    val questionNo: Int,
)

/**
 * 부모 답변에 그대로 있는 구절을 인용한 후보만 프로필 항목으로 남기고 1부터 번호를 매긴다.
 * 부모가 하지 않은 말이 부모 발언으로 남지 않도록 서버가 직접 대조한다.
 */
fun groundProfileItems(
    drafts: List<DraftProfileItem>,
    answers: Map<Int, String>,
): List<CloneProfileItem> =
    drafts
        .map { it.copy(summary = it.summary.trim(), quote = it.quote.trim()) }
        .filter { it.summary.isNotEmpty() && it.quote.isNotEmpty() && answers[it.questionNo]?.contains(it.quote) == true }
        .mapIndexed { index, it ->
            CloneProfileItem(id = index + 1, category = it.category, summary = it.summary, quote = it.quote, questionNo = it.questionNo)
        }

/** 부모가 검토에서 고른 항목만 남긴다. */
fun selectApprovedItems(
    draft: List<CloneProfileItem>,
    itemIds: List<Int>,
): List<CloneProfileItem> {
    if (itemIds.isEmpty()) {
        throw ExpectedException("승인할 항목을 하나 이상 골라 주세요.", HttpStatus.BAD_REQUEST)
    }
    if (!draft.map { it.id }.containsAll(itemIds)) {
        throw ExpectedException("프로필 초안에 없는 항목입니다.", HttpStatus.BAD_REQUEST)
    }
    return draft.filter { it.id in itemIds }
}

// AI 서비스 ParentProfile이 분류마다 받는 항목 수다. 넘으면 그 클론과의 대화가 모두 422로 실패한다.
private const val MAX_ITEMS_PER_CATEGORY = 20

/**
 * 승인해 둔 항목에 새로 승인한 항목을 합친다. 부모가 답을 고쳐 지금 [answers](질문 번호별 답변)에 없는 옛 구절은 빼고,
 * 같은 구절을 다시 승인했으면 새 항목으로 바꾼다.
 */
fun mergeApprovedItems(
    approved: List<CloneProfileItem>,
    selected: List<CloneProfileItem>,
    answers: Map<Int, String>,
): List<CloneProfileItem> {
    val kept =
        approved.filter { old ->
            answers[old.questionNo]?.contains(old.quote) == true &&
                selected.none { it.questionNo == old.questionNo && it.quote == old.quote }
        }
    val merged = kept + selected
    if (merged.groupingBy { it.category }.eachCount().any { it.value > MAX_ITEMS_PER_CATEGORY }) {
        throw ExpectedException("분류마다 ${MAX_ITEMS_PER_CATEGORY}개까지 승인할 수 있습니다. 고른 항목을 줄여 주세요.", HttpStatus.BAD_REQUEST)
    }
    return merged
}

fun cloneRequestedMessage(language: MemberLanguage): String =
    when (language) {
        MemberLanguage.KO -> "자녀가 부모 AI 클론을 요청했어요. 부모님 화면에서 확인해 주세요."
        MemberLanguage.EN -> "Your child asked to make a parent AI clone. Please check your parent screen."
        MemberLanguage.JA -> "お子さんから親のAIクローンのリクエストが届きました。親の画面で確認してください。"
    }

fun cloneApprovedMessage(language: MemberLanguage): String =
    when (language) {
        MemberLanguage.KO -> "부모님이 AI 클론을 승인했어요. 이제 대화하고 통화할 수 있어요."
        MemberLanguage.EN -> "Your parent approved the AI clone. You can chat and call now."
        MemberLanguage.JA -> "親がAIクローンを承認しました。もう会話や通話ができます。"
    }
