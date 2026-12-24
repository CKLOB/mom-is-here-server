package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.GuideDone
import com.cklob.momishere.global.ai.client.models.GuideRequest
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

/** routine_task.name 길이. */
private const val ROUTINE_NAME_LENGTH = 50

/** AI 서비스 GuideRequest.question 최대 길이. */
private const val MAX_QUESTION_LENGTH = 500

private const val MAX_LISTED_GUIDES = 100

@Service
@Transactional(readOnly = true)
class GuideServiceImpl(
    private val lifeGuideRepository: LifeGuideRepository,
    private val lifeGuideItemRepository: LifeGuideItemRepository,
    private val lifeGuideSourceRepository: LifeGuideSourceRepository,
    private val routineService: RoutineService,
    private val aiStyleService: AiStyleService,
    private val memberService: MemberService,
    private val aiServiceClient: AiServiceClient,
    private val transactionTemplate: TransactionTemplate,
) : GuideService {
    // AI 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun createGuide(
        memberId: Long,
        reqDto: CreateGuideReqDto,
    ): GuideResDto {
        val question = reqDto.question?.trim()?.takeIf { it.isNotEmpty() }
        if ((question == null) == (reqDto.routineId == null)) {
            throw ExpectedException("question과 routineId 중 하나만 보내야 합니다.", HttpStatus.BAD_REQUEST)
        }
        val title =
            question ?: routineService.getRoutine(memberId, requireNotNull(reqDto.routineId)).name
        val request =
            GuideRequest(
                question = title.take(MAX_QUESTION_LENGTH),
                style = aiStyleService.get(GetAiStyleReqDto(memberId)).style.toGuideStyle(),
                environment = reqDto.environment?.trim()?.takeIf { it.isNotEmpty() },
                experience = reqDto.experience?.trim()?.takeIf { it.isNotEmpty() },
            )
        val language = memberService.findLanguage(memberId)
        val done = aiServiceClient.stream(memberId, "/v1/guides", withLanguage(request, language), GuideDone::class.java)
        val drafts = done.toItemDrafts()
        // AI가 구조화에 실패하면 세 목록이 모두 비어 온다.
        if (drafts.isEmpty()) {
            throw ExpectedException("가이드를 만들지 못했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)
        }
        return requireNotNull(
            transactionTemplate.execute {
                val guide = lifeGuideRepository.save(LifeGuide(memberId = memberId, title = title, routineTaskId = reqDto.routineId))
                val guideId = requireNotNull(guide.id)
                val items =
                    lifeGuideItemRepository.saveAll(
                        drafts.mapIndexed { index, draft ->
                            LifeGuideItem(guideId = guideId, kind = draft.kind, position = index, content = draft.content)
                        },
                    )
                val sources =
                    lifeGuideSourceRepository.saveAll(
                        done.sources.mapIndexed { index, source ->
                            LifeGuideSource(
                                guideId = guideId,
                                position = index,
                                title = source.title.take(200),
                                category = source.category.value,
                                sourceName = source.sourceName.take(100),
                                sourceUrl = source.sourceUrl.take(2048),
                            )
                        },
                    )
                guide.toResDto(items, sources)
            },
        )
    }

    override fun queryGuides(
        memberId: Long,
        reqDto: QueryGuideReqDto,
    ): Page<GuideSummaryResDto> =
        lifeGuideRepository
            .findByMemberIdOrderByIdDesc(memberId, PageRequest.of(reqDto.page, reqDto.size))
            .map { it.toSummaryResDto() }

    // ponytail: 최근 100개만 본다. 더 많이 만드는 회원이 생기면 제목으로 찾는 쿼리를 만든다.
    override fun listGuides(memberId: Long): List<GuideResDto> {
        val guides = lifeGuideRepository.findByMemberIdOrderByIdDesc(memberId, PageRequest.of(0, MAX_LISTED_GUIDES)).content
        if (guides.isEmpty()) return emptyList()
        val ids = guides.mapNotNull { it.id }
        val items = lifeGuideItemRepository.findAllByGuideIdInOrderByPosition(ids).groupBy { it.guideId }
        val sources = lifeGuideSourceRepository.findAllByGuideIdInOrderByPosition(ids).groupBy { it.guideId }
        return guides.map { it.toResDto(items[it.id].orEmpty(), sources[it.id].orEmpty()) }
    }

    override fun findGuide(
        memberId: Long,
        guideId: Long,
    ): GuideResDto? = lifeGuideRepository.findByIdOrNull(guideId)?.takeIf { it.memberId == memberId }?.let(::toResDto)

    @Transactional
    override fun restoreGuide(
        memberId: Long,
        deleted: GuideResDto,
    ): GuideResDto {
        val routineId = deleted.routineTaskId?.takeIf { routineService.findRoutine(memberId, it) != null }
        val guide =
            lifeGuideRepository.save(
                LifeGuide(memberId = memberId, title = deleted.title, routineTaskId = routineId, createdAt = deleted.createdAt),
            )
        val guideId = requireNotNull(guide.id)
        val drafts =
            listOf(
                GuideItemKind.SUPPLY to deleted.supplies,
                GuideItemKind.STEP to deleted.steps,
                GuideItemKind.CHECKLIST to deleted.checklist,
            ).flatMap { (kind, items) -> items.map { kind to it } }
        val items =
            lifeGuideItemRepository.saveAll(
                drafts.mapIndexed { index, (kind, item) ->
                    LifeGuideItem(guideId = guideId, kind = kind, position = index, content = item.content, checked = item.checked)
                },
            )
        val sources =
            lifeGuideSourceRepository.saveAll(
                deleted.sources.mapIndexed { index, source ->
                    LifeGuideSource(guideId, index, source.title, source.category, source.sourceName, source.sourceUrl)
                },
            )
        return guide.toResDto(items, sources)
    }

    // 항목과 출처는 ON DELETE CASCADE로 함께 지워진다.
    @Transactional
    override fun deleteGuide(
        memberId: Long,
        guideId: Long,
    ) = lifeGuideRepository.delete(findOwnedGuide(memberId, guideId))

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
        val guideId = requireNotNull(guide.id)
        return guide.toResDto(
            lifeGuideItemRepository.findAllByGuideIdOrderByPosition(guideId),
            lifeGuideSourceRepository.findAllByGuideIdOrderByPosition(guideId),
        )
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
