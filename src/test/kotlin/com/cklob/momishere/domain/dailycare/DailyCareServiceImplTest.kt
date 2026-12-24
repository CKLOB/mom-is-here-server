package com.cklob.momishere.domain.dailycare

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.bill.BillResDto
import com.cklob.momishere.domain.bill.BillService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.TodayResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.notification.DeviceTokenRepository
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.routine.RoutineCount
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ItemCategory
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DailyCareServiceImplTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val today = LocalDate.of(2026, 12, 27)
    private val now = at("2026-12-27T08:05")
    private val notices = mock(DailyNoticeRepository::class.java)
    private val tokens = mock(DeviceTokenRepository::class.java)
    private val sent = mutableListOf<Triple<Long, String, NotificationKind>>()
    private val pushStates = mutableListOf<TxState>()
    private var canSend = true
    private val notifications =
        mock(NotificationService::class.java) {
            when (it.method.name) {
                "canSendCare" -> canSend
                "saveNotice" -> {
                    sent += Triple(it.getArgument(0), it.getArgument(2), it.getArgument(3))
                    PushMessage(mapOf("t" to Platform.IOS), "엄빠", it.getArgument(2), emptyMap())
                }
                "sendPush" -> {
                    pushStates += currentTxState()
                    null
                }
                else -> null
            }
        }
    private val members =
        mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) }
    private val calendar = mock(CalendarService::class.java)
    private val routines = mock(RoutineService::class.java)
    private val bills = mock(BillService::class.java)
    private val shopping = mock(ShoppingService::class.java)
    private val connections = mock(ConnectService::class.java)
    private val service =
        DailyCareServiceImpl(
            notices,
            tokens,
            notifications,
            members,
            calendar,
            routines,
            bills,
            shopping,
            mock(FamilyRecipeService::class.java),
            connections,
            TransactionTemplate(InMemoryTransactionManager()),
            Clock.fixed(now, zone),
        )

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Seoul")).toInstant()

    private fun event(
        title: String,
        start: String,
    ) = CalendarEventResDto(1L, title, at(start), at(start).plusSeconds(3600))

    private fun receivers(vararg ids: Long) =
        given(tokens.findMemberIdsByPlatformIn(listOf(Platform.ANDROID, Platform.IOS))).willReturn(ids.toList())

    private fun claimable(
        kind: DailyNoticeKind,
        vararg ids: Long,
    ) = ids.forEach { given(notices.claim(it, kind.name, today)).willReturn(1) }

    @Test
    fun `아침 알림은 날씨·일정·공과금을 한 번에 담고 종일 일정과 어제부터 이어진 일정에는 시각을 적지 않는다`() {
        receivers(1L)
        claimable(DailyNoticeKind.MORNING, 1L)
        given(calendar.getToday(1L)).willReturn(
            TodayResDto(
                true,
                listOf(
                    event("치과", "2026-12-27T10:00"),
                    event("은행", "2026-12-27T11:00").copy(completedAt = now),
                    event("엄마 생신", "2026-12-27T00:00"),
                    event("여행", "2026-12-26T19:00"),
                ),
                WeatherForecast("seoul", "맑음", 3.0),
            ),
        )
        given(bills.list(1L)).willReturn(
            listOf(
                BillResDto(1L, "월세", 500_000, 30, 3, today.plusDays(3)),
                BillResDto(2L, "가스비", null, 28, 3, today.plusDays(1)),
            ),
        )

        assertEquals(1, service.sendMorning())

        assertEquals(
            Triple(1L, "좋은 아침이에요!\n맑음 3.0°C\n일정 3개: 여행, 엄마 생신, 10:00 치과\n월세 내는 날까지 3일 남았어요", NotificationKind.CARE),
            sent.single(),
        )
        assertEquals(listOf(TxState.NONE), pushStates)
    }

    @Test
    fun `알릴 것이 없거나 알림을 쉬는 중이거나 이미 보냈으면 보내지 않는다`() {
        receivers(1L)
        claimable(DailyNoticeKind.MORNING, 1L)
        given(calendar.getToday(1L)).willReturn(TodayResDto(false, emptyList(), null))
        assertEquals(0, service.sendMorning())

        given(calendar.getToday(1L)).willReturn(TodayResDto(true, listOf(event("치과", "2026-12-27T10:00")), null))
        canSend = false
        assertEquals(0, service.sendMorning())

        canSend = true
        given(notices.claim(1L, "MORNING", today)).willReturn(0)
        assertEquals(0, service.sendMorning())
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `한 회원이 실패해도 다음 회원에게는 보낸다`() {
        receivers(1L, 2L)
        claimable(DailyNoticeKind.MORNING, 1L, 2L)
        given(calendar.getToday(1L)).willThrow(IllegalStateException("down"))
        given(calendar.getToday(2L)).willReturn(TodayResDto(true, listOf(event("치과", "2026-12-27T10:00")), null))

        assertEquals(1, service.sendMorning())
        assertEquals(listOf(2L), sent.map { it.first })
    }

    @Test
    fun `유통기한이 오늘과 내일까지인 재료를 나눠 알린다`() {
        receivers(1L)
        claimable(DailyNoticeKind.EXPIRY, 1L)
        given(shopping.findExpiring(1L, today, today.plusDays(1))).willReturn(
            listOf(
                OwnedItemResDto(1L, "두부", now, today, category = ItemCategory.FOOD),
                OwnedItemResDto(2L, "우유", now, today.plusDays(1), category = ItemCategory.FOOD),
            ),
        )

        assertEquals(1, service.sendExpiry())
        assertEquals("오늘까지 먹어야 해요: 두부\n내일까지예요: 우유", sent.single().second)
    }

    @Test
    fun `주간 돌아보기는 월요일부터 센다`() {
        receivers(1L)
        claimable(DailyNoticeKind.WEEKLY, 1L)
        given(routines.countCompletions(1L, at("2026-12-21T00:00"), now))
            .willReturn(listOf(RoutineCount("빨래", 2), RoutineCount("청소", 1)))

        assertEquals(1, service.sendWeekly())
        assertEquals("이번 주에 집안일을 3번 했어요: 빨래 2번, 청소 1번\n혼자서도 잘 챙겼네요. 수고했어요!", sent.single().second)
    }

    @Test
    fun `안심 신호는 부모에게만 하루 한 번 간다`() {
        fun connection(
            id: Long,
            relation: RelationType,
            parentId: Long?,
            share: Boolean = true,
        ) = ConnectionResDto(id, id, relation, canShareDaily = share, parentMemberId = parentId)
        // 2번은 부모, 3번은 친구, 4번은 내가 부모인 자녀, 5번은 일상 공유를 끈 부모다
        given(connections.listConnections(1L)).willReturn(
            listOf(
                connection(2L, RelationType.PARENT, 2L),
                connection(3L, RelationType.FRIEND, null),
                connection(4L, RelationType.PARENT, 1L),
                connection(5L, RelationType.PARENT, 5L, share = false),
            ),
        )
        given(members.findDisplayName(1L)).willReturn("민지")
        given(notices.claim(1L, "WELLBEING", today)).willReturn(1, 0)

        assertEquals(listOf(true, false), List(2) { service.sendWellbeing(1L).sent })
        assertEquals(listOf(Triple(2L, "민지님이 오늘 잘 지낸다고 전했어요.", NotificationKind.FAMILY)), sent.toList())

        listOf(connection(3L, RelationType.FRIEND, null), connection(5L, RelationType.PARENT, 5L, share = false)).forEach {
            given(connections.listConnections(1L)).willReturn(listOf(it))
            assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.sendWellbeing(1L) }.status)
        }
        assertEquals(1, sent.size)
    }
}
