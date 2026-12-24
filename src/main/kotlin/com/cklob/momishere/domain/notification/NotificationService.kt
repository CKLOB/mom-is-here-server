package com.cklob.momishere.domain.notification

import java.time.Instant

interface NotificationService {
    fun getSetting(memberId: Long): NotificationSettingResDto

    fun updateSetting(
        memberId: Long,
        reqDto: UpdateNotificationSettingReqDto,
    ): NotificationSettingResDto

    /** now부터 minutes분 동안 알림을 미룬다. */
    fun snooze(
        memberId: Long,
        minutes: Int,
    ): NotificationSettingResDto

    fun registerDeviceToken(
        memberId: Long,
        reqDto: RegisterDeviceTokenReqDto,
    )

    /** 본인 소유 토큰이면 지운다. 토큰이 없거나 다른 회원 소유면 아무 일도 하지 않는다(멱등). */
    fun deleteDeviceToken(
        memberId: Long,
        token: String,
    )

    /** 끄기·미루기·조용한 시간·중복·일일 한도를 모두 통과해야 실제로 보낸다. 문구는 AI 서비스가 만들고, 실패하면 템플릿 문구를 쓴다. 미루기·조용한 시간이면 기록 없이 건너뛰어 다음 실행이 보낸다. */
    fun sendNagging(
        memberId: Long,
        activityKey: String,
        overdueDays: Int = 0,
    )

    /**
     * 잔소리가 아닌 알림(가족 질문·답변 등)의 이력을 저장한다. 부른 쪽 트랜잭션이 있으면 함께 커밋된다.
     * 돌려준 푸시는 커밋한 뒤 트랜잭션 밖에서 [sendPush]로 보낸다. 보낼 푸시가 없으면 null이다. 알림을 끈 회원에게는 이력도 남기지 않는다.
     */
    fun saveNotice(
        memberId: Long,
        title: String,
        body: String,
        kind: NotificationKind = NotificationKind.FAMILY,
        deepLink: String? = null,
    ): PushMessage?

    /** 푸시를 기기마다 보낸다. 실패해도 던지지 않는다. 외부 호출이므로 트랜잭션 안에서 부르지 않는다. */
    fun sendPush(push: PushMessage)

    /** 지금이 조용한 시간이거나 미루기('오늘 그만') 중인지. 안부 전화처럼 알림 밖에서 거는 것도 이 시간에는 쉰다. */
    fun isPaused(
        memberId: Long,
        now: Instant,
    ): Boolean

    /** 지금 생활 알림(CARE) 푸시를 보내도 되는지. 전체 끄기, 생활 알림 끄기, 조용한 시간, 미루기를 모두 본다. */
    fun canSendCare(
        memberId: Long,
        now: Instant,
    ): Boolean

    /** 지금 이 일정 알림을 보내도 되는지. [canSendCare]에 더해 일정 알림 끄기, 중복, 잔소리와 함께 세는 하루 한도를 본다. */
    fun canSendEventReminder(
        memberId: Long,
        dedupKey: String,
        now: Instant,
    ): Boolean

    /** [canSendEventReminder]를 통과하면 중복·한도 기록과 이력을 저장하고 푸시를 돌려준다. 쓰는 법은 [saveNotice]와 같다. */
    fun saveEventReminder(
        memberId: Long,
        dedupKey: String,
        title: String,
        body: String,
        now: Instant,
    ): PushMessage?

    /** 내일 일정에 맞춰 깨워줄지 묻는 제안을 켠 회원. */
    fun findWakeUpProposalMemberIds(): List<Long>

    /** 지금 깨워줄지 물어도 되는지. [canSendEventReminder]와 같고 설정만 다르다. */
    fun canSendWakeUpProposal(
        memberId: Long,
        dedupKey: String,
        now: Instant,
    ): Boolean

    /** [canSendWakeUpProposal]을 통과하면 [saveEventReminder]처럼 저장하고 푸시를 돌려준다. */
    fun saveWakeUpProposal(
        memberId: Long,
        dedupKey: String,
        title: String,
        body: String,
        deepLink: String,
        now: Instant,
    ): PushMessage?

    fun listNotifications(
        memberId: Long,
        reqDto: QueryNotificationHistoryReqDto,
    ): NotificationHistoryListResDto

    fun getUnreadCount(memberId: Long): UnreadNotificationCountResDto

    fun markAsRead(
        memberId: Long,
        notificationId: Long,
    ): NotificationHistoryResDto

    fun markAllAsRead(memberId: Long): ReadAllNotificationsResDto

    /** 보관 기간이 지난 알림 이력을 삭제하고 삭제 건수를 반환한다. */
    fun deleteExpiredHistories(): Int
}
