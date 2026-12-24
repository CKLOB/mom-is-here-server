package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.share.CreatePostReqDto
import com.cklob.momishere.domain.share.ShareService
import com.cklob.momishere.domain.share.UpdatePostReqDto
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Instant

/** 가족과 친구에게 올리는 소식. 글만 다룬다. */
@Component
class PostActions(
    private val shareService: ShareService,
    private val people: ActionPeople,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.POST

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val posts = shareService.listSent(memberId).map { it.toTarget() }
        return if (command.title == null) posts else matchByTitle(command.title, posts) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = shareService.listSent(memberId).find { it.id == target.post?.id }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val post = target?.post
        return when {
            post == null -> {
                val body = command.body ?: throw ActionStop(ActionStatus.INVALID, "올릴 내용을 알려 주세요.")
                val receiverIds = findReceivers(memberId, command).map { it.counterpartMemberId }
                val reqDto = validator.requireValid(CreatePostReqDto(body, receiverIds))
                ({ ActionStep(after = shareService.createPost(memberId, reqDto).toTarget()) })
            }
            kind == ActionKind.UPDATE_POST -> {
                val body = command.body ?: throw nothingToChange()
                val reqDto = validator.requireValid(UpdatePostReqDto(body))
                ({ ActionStep(target, shareService.updatePost(memberId, post.id, reqDto).toTarget()) })
            }
            else -> (
                {
                    shareService.deletePost(memberId, post.id)
                    ActionStep(before = target)
                }
            )
        }
    }

    override fun audience(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): ActionAudience? {
        if (kind.isDelete()) return null
        if (target == null) return findReceivers(memberId, command).let { it.toAudience(it.names(quote = "'")) }
        val targetIds =
            shareService
                .listSent(memberId)
                .find { it.id == target.post?.id }
                ?.targetMemberIds
                .orEmpty()
        val viewers = findShared(memberId).filter { it.counterpartMemberId in targetIds }
        return viewers.toAudience(if (viewers.isEmpty()) "지금은 나만 볼 수 있어요." else "${viewers.names(quote = "'")}도 볼 수 있어요.")
    }

    /** 사람을 말하지 않았으면 앱의 글쓰기 화면처럼 일상 공유를 켠 모두에게 올린다. */
    private fun findReceivers(
        memberId: Long,
        command: ParsedCommand,
    ): List<ConnectionResDto> {
        val shared = findShared(memberId)
        if (shared.isEmpty()) throw ActionStop(ActionStatus.NOT_ALLOWED, "일상 공유를 켠 사람이 없어서 소식을 올릴 수 없어요.")
        val persons = command.person?.split(',')?.mapNotNull { it.trim().ifEmpty { null } } ?: return shared
        return persons.flatMap { people.pick(memberId, it, shared) }.distinct().ifEmpty { shared }
    }

    private fun findShared(memberId: Long) = people.connections(memberId).filter { it.canShareDaily }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val postId = requireNotNull(step.after?.post).id
        val before = step.before?.post
        if (before ==
            null
        ) {
            shareService.deletePost(memberId, postId)
        } else {
            shareService.updatePost(memberId, postId, UpdatePostReqDto(before.caption))
        }
    }
}
