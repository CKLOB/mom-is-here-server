package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.likePattern
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

@Service
@Transactional(readOnly = true)
class TipServiceImpl(
    private val tipRepository: TipRepository,
    private val tipSaveRepository: TipSaveRepository,
    private val tipReportRepository: TipReportRepository,
    private val tipRejectionRepository: TipRejectionRepository,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val tipProperties: TipProperties,
    private val transactionTemplate: TransactionTemplate,
) : TipService {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    override fun create(command: CreateTipCommand): TipResDto {
        val reqDto = command.reqDto
        requireNoPersonalData(reqDto)
        val tip =
            Tip(
                memberId = command.memberId,
                title = reqDto.title.trim(),
                body = reqDto.body.trim(),
                source = trimmedSource(reqDto),
            )
        return tipRepository.save(tip).toResDto()
    }

    @Transactional
    override fun update(command: UpdateTipCommand): TipResDto {
        val reqDto = command.reqDto
        requireNoPersonalData(reqDto)
        val tip = tipRepository.findLockedById(command.tipId)?.takeIf { it.memberId == command.memberId } ?: throw notFound()
        val title = reqDto.title.trim()
        val body = reqDto.body.trim()
        val source = trimmedSource(reqDto)
        // 그대로 다시 보낸 글까지 판정하면 숨긴 글을 통과할 때까지 되풀이해 보낼 수 있다.
        if (tip.title != title || tip.body != body || tip.source != source) tip.edit(title, body, source)
        return tip.toResDto()
    }

    override fun query(reqDto: QueryTipReqDto): Page<TipResDto> {
        val pattern =
            reqDto.keyword
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(::likePattern)
        return tipRepository
            .search(TipReviewStatus.PUBLISHED, pattern, PageRequest.of(reqDto.page, reqDto.size))
            .map { it.toResDto() }
    }

    override fun get(tipId: Long): TipResDto = findPublic(tipId).toResDto()

    override fun querySaved(command: QuerySavedTipCommand): Page<TipResDto> =
        tipRepository
            .findSaved(command.memberId, TipReviewStatus.PUBLISHED, PageRequest.of(command.reqDto.page, command.reqDto.size))
            .map { it.toResDto() }

    override fun queryMine(command: QueryMyTipCommand): Page<MyTipResDto> {
        val page =
            tipRepository.findByMemberIdOrderByIdDesc(
                command.memberId,
                PageRequest.of(command.reqDto.page, command.reqDto.size),
            )
        val tipIds = page.content.mapNotNull { it.id }
        val savedCounts =
            if (tipIds.isEmpty()) {
                emptyMap()
            } else {
                tipSaveRepository
                    .countByTipIdsExcludingMember(tipIds, command.memberId)
                    .associate { it.tipId to it.saveCount }
            }
        return page.map { tip -> tip.toMyResDto(savedCount = savedCounts[tip.id] ?: 0L) }
    }

    @Transactional
    override fun delete(reqDto: TipMemberReqDto) {
        val tip = tipRepository.findByIdAndMemberId(reqDto.tipId, reqDto.memberId) ?: throw notFound()
        tipSaveRepository.deleteAllByTipId(reqDto.tipId)
        tipReportRepository.deleteAllByTipId(reqDto.tipId)
        // 운영자를 기다리던 글을 지우고 다시 올려 AI 판정을 되풀이하지 못하게 거절과 같이 센다.
        if (tip.awaitsOperator()) tipRejectionRepository.save(TipRejection(memberId = tip.memberId))
        tipRepository.delete(tip)
    }

    @Transactional
    override fun save(reqDto: TipMemberReqDto) {
        findPublic(reqDto.tipId)
        if (tipSaveRepository.existsByTipIdAndMemberId(reqDto.tipId, reqDto.memberId)) return
        tipSaveRepository.save(TipSave(tipId = reqDto.tipId, memberId = reqDto.memberId))
    }

    @Transactional
    override fun unsave(reqDto: TipMemberReqDto) {
        tipSaveRepository.deleteByTipIdAndMemberId(reqDto.tipId, reqDto.memberId)
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun report(command: ReportTipCommand): TipReportResDto {
        val (report, reportCount) = requireNotNull(transactionTemplate.execute { saveReport(command) })
        if (reportCount != null) alertOperators(command.tipId, reportCount)
        return report
    }

    /** 다시 판정할 만큼 신고가 쌓였으면 신고 수를, 아니면 null을 함께 돌려준다. */
    private fun saveReport(command: ReportTipCommand): Pair<TipReportResDto, Long?> {
        val tip = tipRepository.findLockedById(command.tipId)?.takeIf { it.isPublic() } ?: throw notFound()
        if (tipReportRepository.existsByTipIdAndMemberId(command.tipId, command.memberId)) {
            throw ExpectedException("이미 신고한 팁입니다.", HttpStatus.CONFLICT)
        }
        val report =
            tipReportRepository
                .save(TipReport(tipId = command.tipId, memberId = command.memberId, reason = command.reason.trim()))
                .toResDto()
        val count = tipReportRepository.countByTipIdAndMemberIdNot(command.tipId, tip.memberId)
        if (command.memberId == tip.memberId || count % REPORTS_PER_RECHECK != 0L) return report to null
        // 신고 수만으로 내리면 몇 명이 짜고 남의 팁을 없앨 수 있다. 게시한 채로 다시 판정하고, 운영자가 게시한 팁은 알리기만 한다.
        if (!tip.operatorPublished) tip.requestRecheck()
        return report to count
    }

    // 신고는 이미 커밋됐다. 운영자 설정이 잘못돼도 신고한 사람의 요청은 성공해야 하므로 로그만 남긴다.
    private fun alertOperators(
        tipId: Long,
        reportCount: Long,
    ) {
        log.warn("Tip reports piled up tipId={} reports={}", tipId, reportCount)
        tipProperties.operatorMemberIds.forEach { operatorId ->
            try {
                notificationService
                    .saveNotice(
                        memberId = operatorId,
                        title = defaultNotificationTitle(MemberLanguage.KO),
                        body = "신고가 ${reportCount}건 쌓인 팁을 확인해 주세요. (팁 번호 $tipId)",
                        kind = NotificationKind.AI,
                    )?.let(notificationService::sendPush)
            } catch (e: Exception) {
                log.warn("Failed to alert tip operator memberId={} tipId={}", operatorId, tipId, e)
            }
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun review(command: ReviewTipCommand): TipResDto =
        transactionTemplate.saveThenPush(notificationService) {
            val tip = tipRepository.findLockedById(command.tipId) ?: throw notFound()
            val changed = tip.reviewStatus != command.reqDto.status
            tip.review(command.reqDto.status, command.reqDto.unverified, command.reqDto.hiddenReason)
            val push = if (changed) notificationService.saveTipReviewed(tip, memberService.findLanguage(tip.memberId)) else null
            tip.toResDto() to listOfNotNull(push)
        }

    private fun requireNoPersonalData(reqDto: CreateTipReqDto) {
        if (listOfNotNull(reqDto.title, reqDto.body, reqDto.source).any(::containsPersonalData)) {
            throw ExpectedException("전화번호나 이메일 주소는 팁에 올릴 수 없습니다.", HttpStatus.BAD_REQUEST)
        }
    }

    private fun trimmedSource(reqDto: CreateTipReqDto): String? = reqDto.source?.trim()?.takeIf { it.isNotEmpty() }

    private fun findPublic(tipId: Long): Tip = tipRepository.findByIdOrNull(tipId)?.takeIf { it.isPublic() } ?: throw notFound()

    private fun notFound() = ExpectedException("팁을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
}
