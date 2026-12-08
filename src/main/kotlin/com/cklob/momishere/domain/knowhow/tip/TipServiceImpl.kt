package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.knowhow.likePattern
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class TipServiceImpl(
    private val tipRepository: TipRepository,
    private val tipSaveRepository: TipSaveRepository,
    private val tipReportRepository: TipReportRepository,
) : TipService {
    @Transactional
    override fun create(command: CreateTipCommand): TipResDto {
        val reqDto = command.reqDto
        if (containsPersonalData(reqDto.title) || containsPersonalData(reqDto.body)) {
            throw ExpectedException("전화번호나 이메일 주소는 팁에 올릴 수 없습니다.", HttpStatus.BAD_REQUEST)
        }
        val tip =
            Tip(
                userId = command.userId,
                title = reqDto.title.trim(),
                body = reqDto.body.trim(),
                source = reqDto.source?.trim()?.takeIf { it.isNotEmpty() },
            )
        return tipRepository.save(tip).toResDto()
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
            .findSaved(command.userId, TipReviewStatus.PUBLISHED, PageRequest.of(command.reqDto.page, command.reqDto.size))
            .map { it.toResDto() }

    @Transactional
    override fun save(reqDto: TipUserReqDto) {
        findPublic(reqDto.tipId)
        if (tipSaveRepository.existsByTipIdAndUserId(reqDto.tipId, reqDto.userId)) return
        tipSaveRepository.save(TipSave(tipId = reqDto.tipId, userId = reqDto.userId))
    }

    @Transactional
    override fun unsave(reqDto: TipUserReqDto) {
        tipSaveRepository.deleteByTipIdAndUserId(reqDto.tipId, reqDto.userId)
    }

    @Transactional
    override fun report(command: ReportTipCommand): TipReportResDto {
        findPublic(command.tipId)
        if (tipReportRepository.existsByTipIdAndUserId(command.tipId, command.userId)) {
            throw ExpectedException("이미 신고한 팁입니다.", HttpStatus.CONFLICT)
        }
        return tipReportRepository
            .save(TipReport(tipId = command.tipId, userId = command.userId, reason = command.reason.trim()))
            .toResDto()
    }

    @Transactional
    override fun review(command: ReviewTipCommand): TipResDto {
        val tip = tipRepository.findByIdOrNull(command.tipId) ?: throw notFound()
        tip.review(command.reqDto.status, command.reqDto.unverified)
        return tip.toResDto()
    }

    private fun findPublic(tipId: Long): Tip = tipRepository.findByIdOrNull(tipId)?.takeIf { it.isPublic() } ?: throw notFound()

    private fun notFound() = ExpectedException("팁을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
}
