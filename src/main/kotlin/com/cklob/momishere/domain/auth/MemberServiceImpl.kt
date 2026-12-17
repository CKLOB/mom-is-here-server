package com.cklob.momishere.domain.auth

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class MemberServiceImpl(
    private val memberRepository: MemberRepository,
) : MemberService {
    override fun getMe(memberId: Long): MemberResDto = findMember(memberId).toResDto()

    @Transactional
    override fun completeOnboarding(memberId: Long): MemberResDto {
        val member = findMember(memberId)
        member.completeOnboarding(Instant.now())
        return member.toResDto()
    }

    private fun findMember(memberId: Long): Member =
        memberRepository.findById(memberId).orElseThrow {
            ExpectedException("회원을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
}
