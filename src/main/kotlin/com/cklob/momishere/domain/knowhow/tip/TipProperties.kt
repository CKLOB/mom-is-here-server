package com.cklob.momishere.domain.knowhow.tip

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("knowhow.tip")
data class TipProperties(
    /** 신고가 쌓인 팁을 알림으로 받을 운영자 회원 ID. */
    val operatorMemberIds: Set<Long> = emptySet(),
)
