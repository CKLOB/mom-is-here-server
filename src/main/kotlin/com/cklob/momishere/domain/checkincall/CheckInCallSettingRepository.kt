package com.cklob.momishere.domain.checkincall

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional

interface CheckInCallSettingRepository : JpaRepository<CheckInCallSetting, Long> {
    fun findByMemberId(memberId: Long): CheckInCallSetting?

    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findAllByEnabledTrue(): List<CheckInCallSetting>

    /** 두 번 눌러 동시에 들어와도 회원당 한 행만 남도록, 없을 때만 기본값 행을 한 문장으로 만든다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value = "INSERT INTO check_in_call_setting (member_id) VALUES (:memberId) ON CONFLICT (member_id) DO NOTHING",
        nativeQuery = true,
    )
    fun insertDefaultIfAbsent(memberId: Long): Int
}
