package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.knowhow.FindKnowledgeGroundingReqDto
import com.cklob.momishere.domain.knowhow.KnowledgeDocumentRepository
import com.cklob.momishere.domain.knowhow.KnowledgeResDto
import com.cklob.momishere.domain.knowhow.KnowledgeService
import com.cklob.momishere.domain.knowhow.toResDto
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** routine_task.name 길이. */
private const val ROUTINE_NAME_LENGTH = 50

@Service
@Transactional(readOnly = true)
class GuideServiceImpl(
    private val lifeGuideRepository: LifeGuideRepository,
    private val lifeGuideItemRepository: LifeGuideItemRepository,
    private val knowledgeService: KnowledgeService,
    private val knowledgeDocumentRepository: KnowledgeDocumentRepository,
    private val routineService: RoutineService,
) : GuideService {
    @Transactional
    override fun createGuide(
        memberId: Long,
        reqDto: CreateGuideReqDto,
    ): GuideResDto {
        val question = reqDto.question?.trim()?.takeIf { it.isNotEmpty() }
        if ((question == null) == (reqDto.routineId == null)) {
            throw ExpectedException("question과 routineId 중 하나만 보내야 합니다.", HttpStatus.BAD_REQUEST)
        }
        val (title, category) =
            if (question != null) {
                question to null
            } else {
                val routine = routineService.getRoutine(memberId, requireNotNull(reqDto.routineId))
                routine.name to knowledgeCategoryOf(routine.category)
            }
        val documents = knowledgeService.findGrounding(FindKnowledgeGroundingReqDto(question = title, category = category))
        val drafts = composeGuideItems(documents)
        if (drafts.isEmpty()) {
            throw ExpectedException("가이드를 만들 생활 지식을 찾지 못했습니다.", HttpStatus.NOT_FOUND)
        }
        val guide = lifeGuideRepository.save(LifeGuide(memberId = memberId, title = title, routineTaskId = reqDto.routineId))
        val items =
            lifeGuideItemRepository.saveAll(
                drafts.mapIndexed { index, draft ->
                    LifeGuideItem(
                        guideId = requireNotNull(guide.id),
                        kind = draft.kind,
                        position = index,
                        content = draft.content,
                        knowledgeDocumentId = draft.knowledgeDocumentId,
                    )
                },
            )
        val usedIds = drafts.map { it.knowledgeDocumentId }.toSet()
        return guide.toResDto(items, documents.filter { it.id in usedIds })
    }

    override fun getGuide(
        memberId: Long,
        guideId: Long,
    ): GuideResDto = toResDto(findOwnedGuide(memberId, guideId))

    @Transactional
    override fun setItemChecked(
        memberId: Long,
        guideId: Long,
        itemId: Long,
        checked: Boolean,
    ): GuideResDto {
        val guide = findOwnedGuide(memberId, guideId)
        val item =
            lifeGuideItemRepository
                .findById(itemId)
                .filter { it.guideId == guideId }
                .orElseThrow { ExpectedException("존재하지 않는 가이드 항목입니다.", HttpStatus.NOT_FOUND) }
        item.checked = checked
        return toResDto(guide)
    }

    @Transactional
    override fun createRoutine(
        memberId: Long,
        guideId: Long,
        reqDto: CreateRoutineFromGuideReqDto,
    ): RoutineResDto {
        val guide = findOwnedGuide(memberId, guideId)
        if (guide.routineTaskId != null) {
            throw ExpectedException("이미 작업이 연결된 가이드입니다.", HttpStatus.CONFLICT)
        }
        val routine =
            routineService.createRoutine(
                memberId,
                CreateRoutineReqDto(
                    name = guide.title.take(ROUTINE_NAME_LENGTH),
                    category = reqDto.category,
                    initialCycleDays = reqDto.initialCycleDays,
                ),
            )
        guide.routineTaskId = routine.id
        return routine
    }

    private fun toResDto(guide: LifeGuide): GuideResDto {
        val items = lifeGuideItemRepository.findAllByGuideIdOrderByPosition(requireNotNull(guide.id))
        val sourceIds = items.mapNotNull { it.knowledgeDocumentId }.distinct()
        val documentsById = knowledgeDocumentRepository.findAllById(sourceIds).associateBy { requireNotNull(it.id) }
        val sources: List<KnowledgeResDto> = sourceIds.mapNotNull { documentsById[it]?.toResDto() }
        return guide.toResDto(items, sources)
    }

    private fun findOwnedGuide(
        memberId: Long,
        guideId: Long,
    ): LifeGuide {
        val guide =
            lifeGuideRepository.findById(guideId).orElseThrow {
                ExpectedException("존재하지 않는 가이드입니다.", HttpStatus.NOT_FOUND)
            }
        if (guide.memberId != memberId) {
            throw ExpectedException("본인의 가이드만 볼 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return guide
    }
}
