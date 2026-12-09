package com.cklob.momishere.domain.auth

import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProperties
import com.cklob.momishere.global.security.JwtProvider
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class AuthServiceImpl(
    private val memberRepository: MemberRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtProvider: JwtProvider,
    private val jwtProperties: JwtProperties,
    private val eventPublisher: ApplicationEventPublisher,
) : AuthService {
    @Transactional
    override fun signUp(reqDto: SignUpReqDto): MemberResDto {
        if (memberRepository.existsByEmail(reqDto.email)) {
            throw ExpectedException("이미 가입된 이메일입니다.", HttpStatus.CONFLICT)
        }
        val member =
            memberRepository.save(
                Member(
                    email = reqDto.email,
                    passwordHash = passwordEncoder.encode(reqDto.password),
                    nickname = reqDto.nickname,
                ),
            )
        return member.toResDto()
    }

    @Transactional
    override fun login(reqDto: LoginReqDto): TokenResDto {
        val member =
            memberRepository.findByEmail(reqDto.email)
                ?: throw ExpectedException("이메일 또는 비밀번호가 올바르지 않습니다.", HttpStatus.UNAUTHORIZED)
        if (!passwordEncoder.matches(reqDto.password, member.passwordHash)) {
            throw ExpectedException("이메일 또는 비밀번호가 올바르지 않습니다.", HttpStatus.UNAUTHORIZED)
        }
        return issueTokens(requireNotNull(member.id))
    }

    @Transactional
    override fun reissue(reqDto: ReissueReqDto): TokenResDto {
        val tokenHash = hashToken(reqDto.refreshToken)
        val refreshToken =
            refreshTokenRepository.findByTokenHash(tokenHash)
                ?: throw ExpectedException("유효하지 않은 refreshToken입니다.", HttpStatus.UNAUTHORIZED)
        refreshTokenRepository.delete(refreshToken)
        if (isExpired(refreshToken.expiresAt)) {
            throw ExpectedException("만료된 refreshToken입니다.", HttpStatus.UNAUTHORIZED)
        }
        return issueTokens(refreshToken.memberId)
    }

    @Transactional
    override fun logout(memberId: Long) {
        refreshTokenRepository.deleteByMemberId(memberId)
    }

    @Transactional
    override fun withdraw(memberId: Long) {
        eventPublisher.publishEvent(MemberWithdrawnEvent(memberId))
        memberRepository.deleteById(memberId)
    }

    private fun issueTokens(memberId: Long): TokenResDto {
        val accessToken = jwtProvider.createAccessToken(memberId)
        val refreshTokenValue = generateRefreshTokenValue()
        refreshTokenRepository.save(
            RefreshToken(
                memberId = memberId,
                tokenHash = hashToken(refreshTokenValue),
                expiresAt = Instant.now().plusSeconds(jwtProperties.refreshTokenExpirationDays * 24 * 60 * 60),
            ),
        )
        return TokenResDto(accessToken = accessToken, refreshToken = refreshTokenValue)
    }
}
