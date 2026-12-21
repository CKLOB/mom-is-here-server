package com.cklob.momishere.domain.notification

/** 실제 발송 수단(FCM 등)을 감춘다. 교체는 이 인터페이스의 새 구현을 빈으로 등록하는 것으로 끝난다. */
interface PushSender {
    fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
    )
}
