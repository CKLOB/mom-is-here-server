package com.cklob.momishere.domain.dailycare

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface DailyNoticeRepository : JpaRepository<DailyNotice, Long> {
    fun existsByMemberIdAndKindAndLastSentOn(
        memberId: Long,
        kind: DailyNoticeKind,
        lastSentOn: LocalDate,
    ): Boolean

    /** 오늘 몫을 잡는다. 이미 보냈거나 다른 실행이 먼저 잡았으면 0이다. */
    @Modifying
    @Query(
        value =
            "INSERT INTO daily_notice (member_id, kind, last_sent_on) VALUES (:memberId, :kind, :today) " +
                "ON CONFLICT (member_id, kind) DO UPDATE SET last_sent_on = EXCLUDED.last_sent_on " +
                "WHERE daily_notice.last_sent_on < EXCLUDED.last_sent_on",
        nativeQuery = true,
    )
    fun claim(
        memberId: Long,
        kind: String,
        today: LocalDate,
    ): Int
}
