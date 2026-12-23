package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.saveFamilyNotice
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

private const val INVITE_EXPIRATION_DAYS = 7L
private const val CODE_GENERATION_MAX_ATTEMPTS = 5

@Service
@Transactional(readOnly = true)
class ConnectServiceImpl(
    private val connectionInviteRepository: ConnectionInviteRepository,
    private val connectionRepository: ConnectionRepository,
    private val memberService: MemberService,
    private val eventPublisher: ApplicationEventPublisher,
    private val notificationService: NotificationService,
    private val transactionTemplate: TransactionTemplate,
    private val inviteLinkProperties: InviteLinkProperties = InviteLinkProperties(),
) : ConnectService {
    @Transactional
    override fun createInvite(
        inviterId: Long,
        reqDto: CreateInviteReqDto,
    ): InviteResDto {
        val invite =
            connectionInviteRepository.save(
                ConnectionInvite(
                    inviterId = inviterId,
                    code = newUniqueCode(),
                    relationType = reqDto.relationType,
                    expiresAt = Instant.now().plusSeconds(INVITE_EXPIRATION_DAYS * 24 * 60 * 60),
                ),
            )
        return invite.toResDto(shareUrl = inviteLinkProperties.buildInviteUrl(invite.code))
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun acceptInvite(
        memberId: Long,
        code: String,
    ): ConnectionResDto = transactionTemplate.saveThenPush(notificationService) { saveAccept(memberId, code) }

    private fun saveAccept(
        memberId: Long,
        code: String,
    ): Pair<ConnectionResDto, List<PushMessage>> {
        val invite = findUsableInvite(code)
        if (invite.inviterId == memberId) {
            throw ExpectedException("자기 자신이 만든 초대는 수락할 수 없습니다.", HttpStatus.BAD_REQUEST)
        }
        val (lowId, highId) = canonicalPair(invite.inviterId, memberId)
        val existing = connectionRepository.findByMemberLowIdAndMemberHighId(lowId, highId)
        val parentMemberId = parentMemberIdOnAccept(invite.relationType, memberId)
        // 관계는 바꾸지 않는다. 조용히 옛 관계로 두면 초대만 쓰이고 부모 기능은 계속 안 된다
        if (existing != null && (existing.relationType != invite.relationType || existing.parentMemberId != parentMemberId)) {
            throw ExpectedException("이미 다른 관계로 연결돼 있어요. 연결을 끊고 다시 초대받아 주세요.", HttpStatus.CONFLICT)
        }
        invite.status = InviteStatus.ACCEPTED
        invite.respondedByMemberId = memberId
        invite.respondedAt = Instant.now()

        val connection =
            existing
                ?: connectionRepository.save(
                    Connection(
                        memberLowId = lowId,
                        memberHighId = highId,
                        relationType = invite.relationType,
                        parentMemberId = parentMemberId,
                    ),
                )
        val push = notify(invite.inviterId) { inviteAcceptedMessage(it, memberService.findDisplayName(memberId), invite.relationType) }
        return connection.toResDto(memberId, memberService.findDisplayName(connection.counterpartOf(memberId))) to listOfNotNull(push)
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun rejectInvite(
        memberId: Long,
        code: String,
    ) = transactionTemplate.saveThenPush(notificationService) { Unit to listOfNotNull(saveReject(memberId, code)) }

    private fun saveReject(
        memberId: Long,
        code: String,
    ): PushMessage? {
        val invite = findUsableInvite(code)
        if (invite.inviterId == memberId) {
            throw ExpectedException("자기 자신이 만든 초대는 거절할 수 없습니다.", HttpStatus.BAD_REQUEST)
        }
        invite.status = InviteStatus.REJECTED
        invite.respondedByMemberId = memberId
        invite.respondedAt = Instant.now()
        return notify(invite.inviterId) { inviteRejectedMessage(it, memberService.findDisplayName(memberId)) }
    }

    override fun listConnections(memberId: Long): List<ConnectionResDto> {
        val connections = connectionRepository.findAllByMemberLowIdOrMemberHighId(memberId, memberId)
        val displayNames = memberService.findDisplayNames(connections.map { it.counterpartOf(memberId) })
        return connections.map { it.toResDto(memberId, displayNames[it.counterpartOf(memberId)]) }
    }

    @Transactional
    override fun updateSharePermission(
        memberId: Long,
        connectionId: Long,
        reqDto: UpdateSharePermissionReqDto,
    ): ConnectionResDto {
        val connection = findOwnedConnection(memberId, connectionId)
        connection.changeSharesDaily(memberId, reqDto.canShareDaily)
        return connection.toResDto(memberId, memberService.findDisplayName(connection.counterpartOf(memberId)))
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun disconnect(
        memberId: Long,
        connectionId: Long,
    ) = transactionTemplate.saveThenPush(notificationService) { Unit to listOfNotNull(saveDisconnect(memberId, connectionId)) }

    private fun saveDisconnect(
        memberId: Long,
        connectionId: Long,
    ): PushMessage? {
        val connection = findOwnedConnection(memberId, connectionId)
        connectionRepository.delete(connection)
        val parentId = connection.parentMemberId
        val childId = parentId?.let { connection.counterpartOf(it) }
        eventPublisher.publishEvent(
            ConnectionDeletedEvent(
                memberLowId = connection.memberLowId,
                memberHighId = connection.memberHighId,
                parentId = parentId,
                childId = childId,
            ),
        )
        return notify(connection.counterpartOf(memberId)) { disconnectedMessage(it, memberService.findDisplayName(memberId)) }
    }

    private fun notify(
        receiverId: Long,
        body: (MemberLanguage) -> String,
    ): PushMessage? {
        val language = memberService.findLanguage(receiverId)
        return notificationService.saveFamilyNotice(receiverId, language, body(language))
    }

    override fun getInvitePageStatus(code: String): InvitePageStatus = resolveInvitePageStatus(connectionInviteRepository.findByCode(code))

    override fun getInviteRelation(code: String): RelationType? = connectionInviteRepository.findByCode(code)?.relationType

    override fun getInviteLanguage(code: String): MemberLanguage? =
        connectionInviteRepository.findByCode(code)?.let { memberService.findLanguage(it.inviterId) }

    private fun findUsableInvite(code: String): ConnectionInvite {
        val invite =
            connectionInviteRepository.findByCode(code)
                ?: throw ExpectedException("존재하지 않는 초대 코드입니다.", HttpStatus.NOT_FOUND)
        if (!isInviteUsable(invite.status, invite.expiresAt)) {
            throw ExpectedException("만료되었거나 이미 처리된 초대입니다.", HttpStatus.GONE)
        }
        return invite
    }

    private fun findOwnedConnection(
        memberId: Long,
        connectionId: Long,
    ): Connection {
        val connection =
            connectionRepository.findLockedById(connectionId)
                ?: throw ExpectedException("존재하지 않는 연결입니다.", HttpStatus.NOT_FOUND)
        if (connection.memberLowId != memberId && connection.memberHighId != memberId) {
            throw ExpectedException("본인의 연결만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return connection
    }

    private fun newUniqueCode(): String {
        repeat(CODE_GENERATION_MAX_ATTEMPTS) {
            val code = generateInviteCode()
            if (!connectionInviteRepository.existsByCode(code)) return code
        }
        throw ExpectedException("초대 코드를 만들지 못했습니다. 다시 시도해 주세요.", HttpStatus.INTERNAL_SERVER_ERROR)
    }
}

private fun Connection.counterpartOf(viewerId: Long): Long = if (memberLowId == viewerId) memberHighId else memberLowId

private fun Connection.toResDto(
    viewerId: Long,
    displayName: String?,
) = ConnectionResDto(
    id = requireNotNull(id),
    counterpartMemberId = counterpartOf(viewerId),
    relationType = relationType,
    canShareDaily = sharesDaily(viewerId),
    parentMemberId = parentMemberId,
    displayName = displayName,
    counterpartSharesDaily = sharesDaily(counterpartOf(viewerId)),
)
