package com.cklob.momishere.domain.ai

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface AiStyleSettingRepository : JpaRepository<AiStyleSetting, Long> {
    /** 두 번 눌러 동시에 들어와도 회원당 한 행만 남도록 한 문장으로 저장한다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value =
            "INSERT INTO ai_style_setting (member_id, style) VALUES (:memberId, :style) " +
                "ON CONFLICT (member_id) DO UPDATE SET style = EXCLUDED.style",
        nativeQuery = true,
    )
    fun saveStyle(
        memberId: Long,
        style: String,
    ): Int
}
