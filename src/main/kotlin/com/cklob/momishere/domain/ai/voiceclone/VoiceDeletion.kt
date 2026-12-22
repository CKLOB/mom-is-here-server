package com.cklob.momishere.domain.ai.voiceclone

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant

/** 공급자에서 아직 지우지 못한 음색. 탈퇴한 뒤에도 남으므로 누구의 음색인지는 저장하지 않는다. */
@Entity
@Table(name = "voice_deletion")
class VoiceDeletion(
    @Column(nullable = false, length = 100)
    val providerVoiceId: String,
    @Column(nullable = false)
    var attempts: Int = 0,
    /** 처음에는 요청이 커밋 직후 직접 시도한다. 그동안 스케줄러가 같은 행을 잡지 않게 뒤로 둔다. */
    @Column(nullable = false)
    var nextAttemptAt: Instant = Instant.now().plus(voiceDeletionRetryDelay(0)),
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)

/** 음색 삭제 재시도 간격: 1분에서 시작해 두 배씩, 최대 256분(약 4시간). */
fun voiceDeletionRetryDelay(attempts: Int): Duration = Duration.ofMinutes(1L shl attempts.coerceIn(0, 8))
