package com.cklob.momishere.domain.auth

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

private const val MAX_DISPLAY_NAME_LENGTH = 50

@Service
@Transactional(readOnly = true)
class MemberServiceImpl(
    private val memberRepository: MemberRepository,
) : MemberService {
    override fun getMe(memberId: Long): MemberResDto = findMember(memberId).toResDto()

    @Transactional
    override fun updateProfile(
        memberId: Long,
        reqDto: UpdateMemberReqDto,
    ): MemberResDto {
        val member = findMember(memberId)
        reqDto.displayName?.let { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                throw ExpectedException("표시 이름은 필수입니다.", HttpStatus.BAD_REQUEST)
            }
            if (trimmed.length > MAX_DISPLAY_NAME_LENGTH) {
                throw ExpectedException("표시 이름은 ${MAX_DISPLAY_NAME_LENGTH}자 이하여야 합니다.", HttpStatus.BAD_REQUEST)
            }
            member.nickname = trimmed
        }
        reqDto.language?.let { member.language = it }
        return member.toResDto()
    }

    @Transactional
    override fun completeOnboarding(memberId: Long): MemberResDto {
        val member = findMember(memberId)
        member.completeOnboarding(Instant.now())
        return member.toResDto()
    }

    override fun findLanguage(memberId: Long): MemberLanguage =
        memberRepository.findById(memberId).map { it.language }.orElse(MemberLanguage.KO)

    override fun findDisplayName(memberId: Long): String? = memberRepository.findById(memberId).map { it.nickname }.orElse(null)

    override fun findDisplayNames(memberIds: Collection<Long>): Map<Long, String> {
        val uniqueIds = memberIds.distinct()
        if (uniqueIds.isEmpty()) return emptyMap()
        return memberRepository.findAllById(uniqueIds).associate { requireNotNull(it.id) to it.nickname }
    }

    private fun findMember(memberId: Long): Member =
        memberRepository.findById(memberId).orElseThrow {
            ExpectedException("회원을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
}
