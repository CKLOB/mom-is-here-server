package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.apis.CloneApi
import com.cklob.momishere.global.ai.client.models.ProfileDraftRequest
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

@Service
@Transactional(readOnly = true)
class CloneServiceImpl(
    private val parentCloneRepository: ParentCloneRepository,
    private val cloneInterviewAnswerRepository: CloneInterviewAnswerRepository,
    private val connectService: ConnectService,
    private val consentService: ConsentService,
    private val aiServiceClient: AiServiceClient,
    private val transactionTemplate: TransactionTemplate,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
) : CloneService {
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun request(reqDto: RequestCloneReqDto): CloneResDto = saveThenPush { saveRequest(reqDto) }

    /** 상태 변경과 알림 이력을 함께 커밋한 뒤 트랜잭션 밖에서 푸시한다. 저장이 실패하면 푸시하지 않는다. */
    private fun <T : Any> saveThenPush(save: () -> Pair<T, PushMessage?>): T {
        val (res, push) = requireNotNull(transactionTemplate.execute { save() })
        push?.let(notificationService::sendPush)
        return res
    }

    // 앱은 `/family`를 가족 탭으로 연다. 부모는 거기 배너로 동의·인터뷰 화면에 들어간다.
    private fun saveNotice(
        memberId: Long,
        body: (MemberLanguage) -> String,
    ): PushMessage? {
        val language = memberService.findLanguage(memberId)
        return notificationService.saveNotice(
            memberId = memberId,
            title = defaultNotificationTitle(language),
            body = body(language),
            kind = NotificationKind.FAMILY,
            deepLink = "/family",
        )
    }

    private fun saveRequest(reqDto: RequestCloneReqDto): Pair<CloneResDto, PushMessage?> {
        consentService.requireAgreed(reqDto.childId, ConsentType.CLONE)
        val connection =
            connectService.listConnections(reqDto.childId).find { it.id == reqDto.connectionId }
                ?: throw ExpectedException("존재하지 않는 연결입니다.", HttpStatus.NOT_FOUND)
        if (!connection.isCounterpartParent()) {
            throw ExpectedException("부모로 연결된 사람에게만 클론을 요청할 수 있습니다.", HttpStatus.BAD_REQUEST)
        }
        val parentId = connection.counterpartMemberId
        if (parentCloneRepository.existsByChildIdAndParentIdAndStatusNot(reqDto.childId, parentId, CloneStatus.RELEASED)) {
            throw ExpectedException("이미 진행 중인 클론이 있습니다.", HttpStatus.CONFLICT)
        }
        val clone =
            parentCloneRepository
                .save(
                    ParentClone(childId = reqDto.childId, parentId = parentId, parentLabel = reqDto.parentLabel),
                ).toResDto()
        return clone to saveNotice(parentId, ::cloneRequestedMessage)
    }

    override fun list(reqDto: ListClonesReqDto): List<CloneResDto> =
        parentCloneRepository.findAllByChildIdOrParentIdOrderByIdDesc(reqDto.memberId, reqDto.memberId).map { it.toResDto() }

    @Transactional
    override fun consent(reqDto: CloneTargetReqDto): CloneResDto {
        val clone = lockAsParent(reqDto)
        consentService.requireAgreed(clone.parentId, ConsentType.CLONE)
        clone.apply(CloneAction.CONSENT)
        return clone.toResDto()
    }

    override fun getInterview(reqDto: CloneTargetReqDto): CloneInterviewResDto = findAsParent(reqDto).toInterviewResDto()

    @Transactional
    override fun answer(reqDto: AnswerInterviewReqDto): CloneInterviewResDto {
        val clone = lockAsParent(CloneTargetReqDto(reqDto.memberId, reqDto.cloneId))
        consentService.requireAgreed(clone.parentId, ConsentType.CLONE)
        val question = findInterviewQuestion(reqDto.questionNo)
        clone.apply(CloneAction.ANSWER)
        clone.draftProfile = emptyList()
        val active = clone.status == CloneStatus.ACTIVE
        val saved = cloneInterviewAnswerRepository.findByCloneIdAndQuestionNo(requireNotNull(clone.id), question.no)
        if (saved == null) {
            cloneInterviewAnswerRepository.save(
                CloneInterviewAnswer(
                    cloneId = requireNotNull(clone.id),
                    questionNo = question.no,
                    question = question.text,
                    answer = reqDto.answer,
                    pending = active,
                ),
            )
        } else {
            if (active && saved.answer != reqDto.answer) saved.pending = true
            saved.answer = reqDto.answer
            saved.answeredAt = clone.updatedAt
        }
        return clone.toInterviewResDto()
    }

    // AI 서비스 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun generateProfile(reqDto: CloneTargetReqDto): CloneProfileResDto {
        val clone = findAsParent(reqDto)
        consentService.requireAgreed(clone.parentId, ConsentType.CLONE)
        nextStatus(clone.status, CloneAction.GENERATE_PROFILE)
        val answers = findAnswersToReview(clone)
        if (answers.isEmpty()) {
            throw ExpectedException("인터뷰 질문에 먼저 답해 주세요.", HttpStatus.BAD_REQUEST)
        }
        val draft =
            aiServiceClient.call(
                reqDto.memberId,
            ) { CloneApi(it).profileDraftV1CloneProfileDraftPost(ProfileDraftRequest(toInterviewTurns(answers))) }
        val items = groundProfileItems(toDraftItems(draft, answers), answers.associate { it.questionNo to it.answer })
        if (items.isEmpty()) {
            throw ExpectedException("답변에서 프로필 항목을 만들지 못했습니다. 답변을 조금 더 자세히 적어 주세요.", HttpStatus.UNPROCESSABLE_ENTITY)
        }
        return requireNotNull(
            transactionTemplate.execute {
                val current = lockAsParent(reqDto)
                current.apply(CloneAction.GENERATE_PROFILE)
                // 만드는 동안 답변을 고치거나 승인했으면 옛 답변의 초안을 남기지 않는다.
                if (findAnswersToReview(current).map { it.questionNo to it.answer } != answers.map { it.questionNo to it.answer }) {
                    throw ExpectedException("그사이 답변이 바뀌었습니다. 프로필 초안을 다시 만들어 주세요.", HttpStatus.CONFLICT)
                }
                // AI가 항목 번호로 출처를 밝히므로 승인해 둔 항목과 겹치지 않게 이어서 매긴다.
                val lastId = current.approvedProfile.maxOfOrNull { it.id } ?: 0
                current.draftProfile = items.map { it.copy(id = lastId + it.id) }
                current.toProfileResDto()
            },
        )
    }

    /** 부모가 아직 검토하지 않은 답변. 활성 클론은 승인을 마친 답변을 다시 검토하지 않는다. */
    private fun findAnswersToReview(clone: ParentClone): List<CloneInterviewAnswer> =
        cloneInterviewAnswerRepository
            .findAllByCloneIdOrderByQuestionNoAsc(requireNotNull(clone.id))
            .filter { clone.status != CloneStatus.ACTIVE || it.pending }

    override fun getProfile(reqDto: CloneTargetReqDto): CloneProfileResDto = findAsParent(reqDto).toProfileResDto()

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun approve(reqDto: ApproveProfileReqDto): CloneProfileResDto = saveThenPush { saveApproval(reqDto) }

    private fun saveApproval(reqDto: ApproveProfileReqDto): Pair<CloneProfileResDto, PushMessage?> {
        val clone = lockAsParent(CloneTargetReqDto(reqDto.memberId, reqDto.cloneId))
        val selected = selectApprovedItems(clone.draftProfile, reqDto.itemIds)
        val wasActive = clone.status == CloneStatus.ACTIVE
        val answers = cloneInterviewAnswerRepository.findAllByCloneIdOrderByQuestionNoAsc(requireNotNull(clone.id))
        val merged = mergeApprovedItems(clone.approvedProfile, selected, answers.associate { it.questionNo to it.answer })
        clone.apply(CloneAction.APPROVE)
        clone.approvedProfile = merged
        clone.draftProfile = emptyList()
        // 답변이 바뀌면 초안을 비우므로 초안이 있으면 모든 답변을 검토한 것이다. 고르지 않은 항목은 버린다.
        answers.forEach { it.pending = false }
        if (wasActive) return clone.toProfileResDto() to null
        // 부모가 새 클론을 승인했으므로 전에 끈 뒤 해제한 클론의 끄기도 푼다.
        parentCloneRepository.findAllByChildIdAndParentId(clone.childId, clone.parentId).forEach { it.pausedAt = null }
        return clone.toProfileResDto() to saveNotice(clone.childId, ::cloneApprovedMessage)
    }

    @Transactional
    override fun setEnabled(reqDto: SetCloneEnabledReqDto): CloneResDto {
        val clone = lockAsParent(CloneTargetReqDto(reqDto.memberId, reqDto.cloneId))
        // 끈 뒤 해제한 클론은 켜기만 할 수 있다. 그 부모의 가족 지식이 다시 쓰인다.
        if (clone.status != CloneStatus.ACTIVE && (clone.pausedAt == null || !reqDto.enabled)) {
            throw ExpectedException("활성 상태인 클론만 끄고 켤 수 있습니다.", HttpStatus.CONFLICT)
        }
        if (reqDto.enabled != (clone.pausedAt == null)) {
            clone.updatedAt = Instant.now()
            clone.pausedAt = if (reqDto.enabled) null else clone.updatedAt
        }
        return clone.toResDto()
    }

    @Transactional
    override fun release(reqDto: CloneTargetReqDto) {
        val clone = requireParticipating(parentCloneRepository.findLockedById(reqDto.cloneId), reqDto)
        clone.apply(CloneAction.RELEASE)
        clone.draftProfile = emptyList()
        clone.approvedProfile = emptyList()
        cloneInterviewAnswerRepository.deleteAllByCloneId(requireNotNull(clone.id))
    }

    override fun findUsableProfile(reqDto: FindUsableProfileReqDto): List<CloneProfileItem> =
        findUsableClone(reqDto)?.profile ?: emptyList()

    override fun findUsableClone(reqDto: FindUsableProfileReqDto): UsableClone? {
        val clone = parentCloneRepository.findByIdOrNull(reqDto.cloneId) ?: return null
        val usable =
            clone.childId == reqDto.childId &&
                clone.status == CloneStatus.ACTIVE &&
                clone.pausedAt == null &&
                consentService.isAgreed(clone.childId, ConsentType.CLONE) &&
                consentService.isAgreed(clone.parentId, ConsentType.CLONE) &&
                connectService.listConnections(clone.childId).any {
                    it.counterpartMemberId == clone.parentId && it.relationType == RelationType.PARENT
                }
        return if (usable) UsableClone(clone.parentId, clone.parentLabel, clone.approvedProfile) else null
    }

    override fun findPausedParentIds(childId: Long): Set<Long> =
        parentCloneRepository.findAllByChildIdAndPausedAtIsNotNull(childId).map { it.parentId }.toSet()

    /** 연결을 끊으면 그 부모-자녀 쌍의 클론과 인터뷰 답변·프로필을 모두 지운다. */
    @EventListener
    @Transactional
    fun onConnectionDeleted(event: ConnectionDeletedEvent) {
        val clones =
            if (event.parentId != null && event.childId != null) {
                parentCloneRepository.findAllByChildIdAndParentId(event.childId, event.parentId)
            } else {
                val pair = listOf(event.memberLowId, event.memberHighId)
                parentCloneRepository.findAllByChildIdInAndParentIdIn(pair, pair)
            }
        deleteClones(clones)
    }

    /** 회원 탈퇴 시 본인이 자녀나 부모로 참여한 클론과 인터뷰 답변을 모두 지운다. */
    @EventListener
    @Transactional
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) {
        deleteClones(parentCloneRepository.findAllByChildIdOrParentIdOrderByIdDesc(event.memberId, event.memberId))
    }

    private fun deleteClones(clones: List<ParentClone>) {
        if (clones.isEmpty()) return
        val cloneIds = clones.mapNotNull { it.id }
        if (cloneIds.isNotEmpty()) {
            cloneInterviewAnswerRepository.deleteAllByCloneIdIn(cloneIds)
        }
        parentCloneRepository.deleteAll(clones)
    }

    // 참여하지 않은 클론은 있는지도 드러내지 않도록 404로 응답한다.
    private fun requireParticipating(
        clone: ParentClone?,
        reqDto: CloneTargetReqDto,
    ): ParentClone =
        clone?.takeIf { it.childId == reqDto.memberId || it.parentId == reqDto.memberId }
            ?: throw ExpectedException("클론을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    private fun findAsParent(reqDto: CloneTargetReqDto): ParentClone =
        requireParent(parentCloneRepository.findByIdOrNull(reqDto.cloneId), reqDto)

    /** 바꿀 때는 쓰기 트랜잭션 안에서 행을 잠그고 읽는다. */
    private fun lockAsParent(reqDto: CloneTargetReqDto): ParentClone =
        requireParent(parentCloneRepository.findLockedById(reqDto.cloneId), reqDto)

    // 동의·인터뷰·검토·승인·끄고 켜기는 부모 본인만 한다.
    private fun requireParent(
        found: ParentClone?,
        reqDto: CloneTargetReqDto,
    ): ParentClone {
        val clone = requireParticipating(found, reqDto)
        if (clone.parentId != reqDto.memberId) {
            throw ExpectedException("부모 본인만 할 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return clone
    }

    private fun ParentClone.toInterviewResDto(): CloneInterviewResDto {
        val answers = cloneInterviewAnswerRepository.findAllByCloneIdOrderByQuestionNoAsc(requireNotNull(id)).associateBy { it.questionNo }
        return CloneInterviewResDto(
            cloneId = requireNotNull(id),
            status = status,
            questions =
                INTERVIEW_QUESTIONS.map {
                    InterviewQuestionResDto(it.no, it.category, it.text, answers[it.no]?.answer, answers[it.no]?.pending == true)
                },
        )
    }
}
