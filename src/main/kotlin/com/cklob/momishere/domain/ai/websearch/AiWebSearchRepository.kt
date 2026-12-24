package com.cklob.momishere.domain.ai.websearch

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface AiWebSearchRepository : JpaRepository<AiWebSearch, Long> {
    /** 두 번 눌러 동시에 들어와도 회원당 한 행만 남도록 한 문장으로 저장한다. 오늘 센 횟수는 그대로 둔다. */
    @Modifying
    @Query(
        value =
            "INSERT INTO ai_web_search (member_id, enabled) VALUES (:memberId, :enabled) " +
                "ON CONFLICT (member_id) DO UPDATE SET enabled = EXCLUDED.enabled",
        nativeQuery = true,
    )
    fun saveEnabled(
        memberId: Long,
        enabled: Boolean,
    ): Int

    /**
     * 회원이 끄지 않았고 [today]에 센 횟수에 [count]를 더해도 [dailyLimit]을 넘지 않으면 세고 1을, 아니면 0을 준다.
     * 확인과 세기가 한 문장이라 동시에 보낸 요청도 한도를 넘지 못한다. 행이 없으면 바로 넣으므로 [count]는 [dailyLimit] 이하여야 한다.
     */
    @Modifying
    @Query(
        value =
            "INSERT INTO ai_web_search AS w (member_id, used_on, used_count) VALUES (:memberId, :today, :count) " +
                "ON CONFLICT (member_id) DO UPDATE SET used_on = EXCLUDED.used_on, " +
                "used_count = CASE WHEN w.used_on = EXCLUDED.used_on THEN w.used_count ELSE 0 END + EXCLUDED.used_count " +
                "WHERE w.enabled " +
                "AND CASE WHEN w.used_on = EXCLUDED.used_on THEN w.used_count ELSE 0 END + EXCLUDED.used_count <= :dailyLimit",
        nativeQuery = true,
    )
    fun reserve(
        memberId: Long,
        today: LocalDate,
        count: Int,
        dailyLimit: Int,
    ): Int

    /** [usedOn]에 센 것 하나를 뺀다. 그사이 날이 바뀌어 새로 세고 있으면 그대로 둔다. */
    @Modifying
    @Query(
        value =
            "UPDATE ai_web_search SET used_count = used_count - 1 " +
                "WHERE member_id = :memberId AND used_on = :usedOn AND used_count > 0",
        nativeQuery = true,
    )
    fun release(
        memberId: Long,
        usedOn: LocalDate,
    ): Int
}
