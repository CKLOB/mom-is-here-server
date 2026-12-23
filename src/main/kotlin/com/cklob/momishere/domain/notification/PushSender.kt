package com.cklob.momishere.domain.notification

/** 실제 발송 수단(FCM 등)을 감춘다. 교체는 이 인터페이스의 새 구현을 빈으로 등록하는 것으로 끝난다. */
interface PushSender {
    /** data는 알림을 눌렀을 때 앱이 읽는 값이다 (docs/spec/notification-history.md §4). */
    fun send(
        token: String,
        platform: Platform,
        title: String,
        body: String,
        data: Map<String, String> = emptyMap(),
    )

    /** 알림 배너 없이 앱이 직접 처리하는 데이터 전용 메시지(예: Android 안부 전화 수신 화면)를 보낸다. ttlSeconds 안에 닿지 못하면 버린다. */
    fun sendData(
        token: String,
        platform: Platform,
        data: Map<String, String>,
        ttlSeconds: Long? = null,
    )
}
