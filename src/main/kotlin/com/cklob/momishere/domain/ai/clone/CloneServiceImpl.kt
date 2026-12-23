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
        val clone = findAsParent(reqDto)
        consentService.requireAgreed(clone.parentId, ConsentType.CLONE)
        clone.apply(CloneAction.CONSENT)
        return clone.toResDto()
    }

    override fun getInterview(reqDto: CloneTargetReqDto): CloneInterviewResDto = findAsParent(reqDto).toInterviewResDto()

    @Transactional
    override fun answer(reqDto: AnswerInterviewReqDto): CloneInterviewResDto {
        val clone = findAsParent(CloneTargetReqDto(reqDto.memberId, reqDto.cloneId))
        val question = findInterviewQuestion(reqDto.questionNo)
        clone.apply(CloneAction.ANSWER)
        clone.draftProfile = emptyList()
        val saved = cloneInterviewAnswerRepository.findByCloneIdAndQuestionNo(requireNotNull(clone.id), question.no)
        if (saved == null) {
            cloneInterviewAnswerRepository.save(
                CloneInterviewAnswer(
                    cloneId = requireNotNull(clone.id),
                    questionNo = question.no,
                    question = question.text,
                    answer = reqDto.answer,
                ),
            )
        } else {
            saved.answer = reqDto.answer
            saved.answeredAt = clone.updatedAt
        }
        return clone.toInterviewResDto()
    }

    // AI 서비스 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun generateProfile(reqDto: CloneTargetReqDto): CloneProfileResDto {
        val clone = findAsParent(reqDto)
        nextStatus(clone.status, CloneAction.GENERATE_PROFILE)
        val answers = cloneInterviewAnswerRepository.findAllByCloneIdOrderByQuestionNoAsc(reqDto.cloneId)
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
                val current = findAsParent(reqDto)
                // ponytail: 생성 중에 답변이 바뀌면 ANSWER가 초안을 비우지만 여기서 덮어쓸 수 있다. 문제가 되면 updatedAt으로 낙관적 잠금을 건다.
                current.apply(CloneAction.GENERATE_PROFILE)
                current.draftProfile = items
                current.toProfileResDto()
            },
        )
    }

    override fun getProfile(reqDto: CloneTargetReqDto): CloneProfileResDto = findAsParent(reqDto).toProfileResDto()

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun approve(reqDto: ApproveProfileReqDto): CloneProfileResDto = saveThenPush { saveApproval(reqDto) }

    private fun saveApproval(reqDto: ApproveProfileReqDto): Pair<CloneProfileResDto, PushMessage?> {
        val clone = findAsParent(CloneTargetReqDto(reqDto.memberId, reqDto.cloneId))
        val approved = selectApprovedItems(clone.draftProfile, reqDto.itemIds)
        clone.apply(CloneAction.APPROVE)
        clone.approvedProfile = approved
        clone.draftProfile = emptyList()
        return clone.toProfileResDto() to saveNotice(clone.childId, ::cloneApprovedMessage)
    }

    @Transactional
    override fun release(reqDto: CloneTargetReqDto) {
        val clone = findParticipating(reqDto)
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
                consentService.isAgreed(clone.childId, ConsentType.CLONE) &&
                consentService.isAgreed(clone.parentId, ConsentType.CLONE) &&
                connectService.listConnections(clone.childId).any {
                    it.counterpartMemberId == clone.parentId && it.relationType == RelationType.PARENT
                }
        return if (usable) UsableClone(clone.parentId, clone.parentLabel, clone.approvedProfile) else null
    }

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
    private fun findParticipating(reqDto: CloneTargetReqDto): ParentClone =
        parentCloneRepository
            .findByIdOrNull(reqDto.cloneId)
            ?.takeIf { it.childId == reqDto.memberId || it.parentId == reqDto.memberId }
            ?: throw ExpectedException("클론을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    // 동의·인터뷰·검토·승인은 부모 본인만 한다.
    private fun findAsParent(reqDto: CloneTargetReqDto): ParentClone {
        val clone = findParticipating(reqDto)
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
            questions = INTERVIEW_QUESTIONS.map { InterviewQuestionResDto(it.no, it.category, it.text, answers[it.no]?.answer) },
        )
    }
}
