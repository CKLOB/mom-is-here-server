package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.bill.BillResDto
import com.cklob.momishere.domain.bill.BillService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ParentQuestionResDto
import com.cklob.momishere.domain.connect.ParentQuestionService
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.knowhow.guide.GuideItemResDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.knowhow.guide.GuideService
import com.cklob.momishere.domain.knowhow.guide.QueryGuideReqDto
import com.cklob.momishere.domain.knowhow.tip.MyTipResDto
import com.cklob.momishere.domain.knowhow.tip.PageReqDto
import com.cklob.momishere.domain.knowhow.tip.QueryMyTipCommand
import com.cklob.momishere.domain.knowhow.tip.QuerySavedTipCommand
import com.cklob.momishere.domain.knowhow.tip.TipReviewStatus
import com.cklob.momishere.domain.knowhow.tip.TipService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.share.ShareService
import com.cklob.momishere.domain.share.SharedPostResDto
import com.cklob.momishere.global.ai.client.models.LifeRecords
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Instant

// 종류마다 이름을 찾아보는 최근 기록의 수
private const val SEARCH_SIZE = 50

// 질문 하나에 넣는 상한이다. AI 서비스 LifeRecords의 상한(20개, 500자)보다 작아야 한다.
private const val MAX_RECORDS = 5
private const val MAX_BILLS = 20
private const val MAX_GUIDES = 2
private const val MAX_GUIDE_ITEMS = 6
private const val MAX_GUIDE_ITEM = 25
private const val MAX_BODY = 200
private const val MAX_NAME = 20
private val PARENT_WORD = Regex("엄마|아빠|어머니|아버지|부모|\\b(mom|dad|mother|father|parents?)\\b|母|父|親", RegexOption.IGNORE_CASE)

/**
 * 말로 물은 앱의 기록을 찾아 AI에 넣을 글로 만든다 (ADR 0028). 화면이 쓰는 서비스로만 읽어 권한이 앱에서 볼 때와 같다.
 *
 * 다른 가족이 쓴 글은 쓴 사람이나 회원이 가족 연결 동의를 철회했으면 뺀다. 그래서 남은 것이 없으면 '없음'이 아니라 null(확인 못 함)이다.
 */
@Service
class LifeRecordService(
    private val tipService: TipService,
    private val guideService: GuideService,
    private val billService: BillService,
    // ParentQuestionService → ChatService → LifeContextService로 다시 이어진다.
    @param:Lazy private val parentQuestionService: ParentQuestionService,
    private val shareService: ShareService,
    private val connectService: ConnectService,
    private val notificationService: NotificationService,
    private val consentService: ConsentService,
) {
    /** null이면 찾지 않은 것과 같다. 빈 목록이면 물어봤지만 없는 것이다. */
    fun find(
        memberId: Long,
        ask: RecordAsk,
        question: LifeQuestion,
    ): LifeRecords? =
        when (ask.topic) {
            RecordTopic.MY_TIP -> {
                val tips = tipService.queryMine(QueryMyTipCommand(memberId, PageReqDto(size = SEARCH_SIZE))).content
                ask.toRecords(pick(question, ask, tips) { it.title }.take(MAX_RECORDS).map { it.toLifeRecord() })
            }
            RecordTopic.SAVED_TIP -> {
                val tips = tipService.querySaved(QuerySavedTipCommand(memberId, PageReqDto(size = SEARCH_SIZE))).content
                val picked = pick(question, ask, tips) { it.title }.take(MAX_RECORDS)
                ask.toRecords(
                    picked.map {
                        "'${clip(
                            it.title,
                            MAX_NAME * 3,
                        )}'${if (it.unverified) " (확인되지 않은 정보)" else ""} ${clip(it.body, MAX_BODY)}"
                    },
                    byOthers = picked.any { it.memberId != memberId },
                )
            }
            RecordTopic.GUIDE -> {
                val guides = guideService.queryGuides(memberId, QueryGuideReqDto(size = SEARCH_SIZE)).content
                val picked = pick(question, ask, guides) { it.title }.take(MAX_GUIDES)
                ask.toRecords(picked.map { guideService.getGuide(memberId, it.id).toLifeRecord() })
            }
            RecordTopic.BILL -> ask.toRecords(pickBills(question, ask, billService.list(memberId)).map { it.toLifeRecord() })
            RecordTopic.SENT_QUESTION -> {
                val asked = parentQuestionService.listSent(memberId).inPeriod(question) { it.answeredAt ?: it.createdAt }
                val visible = withoutWithdrawn(memberId, asked) { it.parentMemberId.takeIf { _ -> it.parentAnswer != null } }
                val picked = visible?.let { pick(question, ask, it) { sent -> sent.question }.take(MAX_RECORDS) }
                picked?.let { ask.toRecords(it.map(::toSentRecord), byOthers = it.any { sent -> sent.parentAnswer != null }) }
            }
            RecordTopic.RECEIVED_QUESTION -> {
                val received = parentQuestionService.listReceived(memberId).inPeriod(question) { it.createdAt }
                val visible = withoutWithdrawn(memberId, received) { it.askerMemberId }
                val picked = visible?.let { pick(question, ask, it) { asked -> asked.question }.take(MAX_RECORDS) }
                picked?.let { ask.toRecords(it.map(::toReceivedRecord), byOthers = it.isNotEmpty()) }
            }
            RecordTopic.SENT_POST -> {
                val posts = shareService.listSent(memberId).inPeriod(question) { it.createdAt }.sortedByDescending { it.createdAt }
                ask.toRecords(pick(question, ask, posts) { it.caption }.take(MAX_RECORDS).map { it.toLifeRecord("내가") })
            }
            RecordTopic.RECEIVED_POST -> findReceivedPosts(memberId, ask, question)
            RecordTopic.UNREAD_NOTIFICATION -> ask.toRecords(listOf("${notificationService.getUnreadCount(memberId).unreadCount}개"))
        }

    private fun findReceivedPosts(
        memberId: Long,
        ask: RecordAsk,
        question: LifeQuestion,
    ): LifeRecords? {
        val received = shareService.listReceived(memberId).inPeriod(question) { it.createdAt }.sortedByDescending { it.createdAt }
        val visible = withoutWithdrawn(memberId, received) { it.authorMemberId } ?: return null
        val parentIds =
            connectService
                .listConnections(memberId)
                .filter { it.isCounterpartParent() }
                .map { it.counterpartMemberId }
                .toSet()
        val named = visible.filter { post -> post.displayName?.let { it.isNotBlank() && it in question.text } == true }
        val byAuthor =
            when {
                named.isNotEmpty() -> named
                parentIds.isNotEmpty() && PARENT_WORD.containsMatchIn(question.text) -> visible.filter { it.authorMemberId in parentIds }
                else -> visible
            }
        val picked = pick(question, ask, byAuthor) { it.caption }.take(MAX_RECORDS)
        return ask.toRecords(
            picked.map { post ->
                val name = post.displayName?.let { clip(it, MAX_NAME) }
                post.toLifeRecord(if (post.authorMemberId in parentIds) "부모님(${name ?: "이름 모름"})이" else "${name ?: "가족"}님이")
            },
            byOthers = picked.isNotEmpty(),
        )
    }

    /** 가족 연결 동의를 철회한 사람의 글을 뺀다. [author]가 null이면 회원이 쓴 것만 든 기록이다. 빼고 나서 남은 것이 없으면 null이다. */
    private fun <T> withoutWithdrawn(
        memberId: Long,
        records: List<T>,
        author: (T) -> Long?,
    ): List<T>? {
        val authors = records.mapNotNull(author).toSet()
        if (authors.isEmpty()) return records
        val withdrawn =
            if (hasWithdrawn(memberId)) authors else authors.filter(::hasWithdrawn).toSet()
        val visible = records.filter { author(it) !in withdrawn }
        return visible.takeIf { it.isNotEmpty() }
    }

    private fun hasWithdrawn(memberId: Long) = consentService.hasWithdrawn(memberId, ConsentType.FAMILY_CONNECT)
}

private fun RecordAsk.toRecords(
    items: List<String>,
    byOthers: Boolean = false,
): LifeRecords? = if (nameOnly && items.isEmpty()) null else LifeRecords(title = topic.title, items = items, byOthers = byOthers)

/** 이름이 맞는 것만 고른다. 없으면 종류를 분명히 물었을 때만 최근 것을 그대로 쓴다. */
private fun <T> pick(
    question: LifeQuestion,
    ask: RecordAsk,
    records: List<T>,
    name: (T) -> String,
): List<T> =
    matchByName(question.text.replace(RECORD_COMMON, " "), records, minLength = 2, name)
        .ifEmpty { if (ask.nameOnly) emptyList() else records }

/** "월세랑 관리비"처럼 여러 개를 물으면 낱말마다 맞는 것을 고른다. */
private fun pickBills(
    question: LifeQuestion,
    ask: RecordAsk,
    bills: List<BillResDto>,
): List<BillResDto> {
    val named =
        question.text
            .replace(RECORD_COMMON, " ")
            .split(" ")
            .flatMap { word -> matchByName(word, bills, minLength = 2) { it.name } }
            .distinct()
    return named.ifEmpty { if (ask.nameOnly) emptyList() else bills }.take(MAX_BILLS)
}

private fun <T> List<T>.inPeriod(
    question: LifeQuestion,
    at: (T) -> Instant,
): List<T> = question.period?.let { period -> filter { period.overlaps(at(it).toKstDate()) } } ?: this

private fun MyTipResDto.toLifeRecord(): String {
    val status =
        when (reviewStatus) {
            TipReviewStatus.PENDING -> "검토 중"
            TipReviewStatus.PUBLISHED -> "공개됨"
            TipReviewStatus.HIDDEN -> "공개되지 않음" + hiddenReason?.let { ", 이유: ${clip(it, MAX_BODY / 2)}" }.orEmpty()
        }
    return "'${clip(title, MAX_NAME * 3)}' ($status) ${clip(body, MAX_BODY)}"
}

private fun GuideResDto.toLifeRecord(): String {
    val items = supplies + steps + checklist
    val (done, left) = items.partition { it.checked }

    fun names(items: List<GuideItemResDto>) =
        items.take(MAX_GUIDE_ITEMS).joinToString(", ") { clip(it.content, MAX_GUIDE_ITEM) } +
            if (items.size > MAX_GUIDE_ITEMS) " 외 ${items.size - MAX_GUIDE_ITEMS}개" else ""
    return listOfNotNull(
        "'${clip(title, MAX_NAME * 3)}' ${items.size}개 중 ${done.size}개 함.",
        done.takeIf { it.isNotEmpty() }?.let { "한 것: ${names(it)}." },
        left.takeIf { it.isNotEmpty() }?.let { "남은 것: ${names(it)}" },
    ).joinToString(" ")
}

private fun BillResDto.toLifeRecord(): String {
    val price = amount?.let { "%,d원".format(it) } ?: "금액은 적지 않음"
    return "${clip(name, MAX_NAME * 3)}: $price, 다음 납부일 ${nextDueOn.toLifeDate()}"
}

private fun toSentRecord(sent: ParentQuestionResDto): String {
    val to = sent.displayName?.let { "${clip(it, MAX_NAME)}님께 보낸 질문" } ?: "보낸 질문"
    val answer = sent.parentAnswer?.let { "답변: ${clip(it, MAX_BODY)}" } ?: "아직 답변 없음"
    return "${sent.createdAt.toKstDate().toLifeDate()} $to: ${clip(sent.question, MAX_BODY)} $answer"
}

private fun toReceivedRecord(received: ParentQuestionResDto): String {
    val from = received.displayName?.let { "${clip(it, MAX_NAME)}님이 보낸 질문" } ?: "받은 질문"
    val answer = received.parentAnswer?.let { "내 답변: ${clip(it, MAX_BODY)}" } ?: "아직 답하지 않음"
    return "${received.createdAt.toKstDate().toLifeDate()} $from: ${clip(received.question, MAX_BODY)} $answer"
}

private fun SharedPostResDto.toLifeRecord(author: String) =
    "${createdAt.toKstDate().toLifeDate()} $author 올린 소식: ${clip(caption, MAX_BODY)}"
