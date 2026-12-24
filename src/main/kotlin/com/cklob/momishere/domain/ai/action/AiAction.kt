package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingItemResDto
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

enum class AiActionState {
    /** 회원이 확인하기를 기다린다. */
    PENDING,

    /** 폰에 맡기고 결과를 기다린다. */
    WAITING,
    DONE,
    UNDONE,

    /** 회원이 취소했거나, 새 명령이 왔거나, 시간이 지났거나, 대상이 바뀌었거나, 폰이 하지 못했다. */
    CANCELED,
}

/** 노하우 하나. 저장하거나 저장을 취소할 때는 다른 사람의 글이라 본문을 남기지 않고 저장했는지([saved])만 본다. */
data class ActionTip(
    val id: Long,
    val title: String,
    val body: String? = null,
    val source: String? = null,
    val saved: Boolean? = null,
)

data class ActionGuideItem(
    val guideId: Long,
    val guideTitle: String,
    val itemId: Long,
    val content: String,
    val checked: Boolean,
)

/** 명령이 바꾸는 것 하나의 값. 하나만 있다. */
data class ActionTarget(
    val event: CalendarEventResDto? = null,
    val task: RoutineResDto? = null,
    val shopping: ShoppingItemResDto? = null,
    val pantry: OwnedItemResDto? = null,
    val tip: ActionTip? = null,
    val familyRecipe: FamilyRecipeResDto? = null,
    val guide: GuideResDto? = null,
    val guideItem: ActionGuideItem? = null,
)

/** 대상 하나의 바꾸기 전과 바꾼 뒤. 새로 만들면 [before]가, 지웠거나 아직 하지 않았으면 [after]가 null이다. 만드는 중인 가이드는 둘 다 null이다. */
data class ActionStep(
    val before: ActionTarget? = null,
    val after: ActionTarget? = null,
)

data class ActionDetail(
    val command: ActionCommand,
    val steps: List<ActionStep>,
    /** 남에게 보이는 일이면 누가 볼 수 있는지 적은 글. 물어볼 때와 달라지면 하지 않는다. */
    val audience: String? = null,
    /** 폰이 실행하는 명령이면 있다. 그때 [command]에는 폰에 줄 값이 없고 [steps]는 비어 있다. */
    val device: DeviceState? = null,
)

/** 실행했거나 확인을 기다리는 명령 하나. 되돌리는 데 쓰고 24시간 뒤 지운다 (docs/spec/ai-action.md). */
@Entity
@Table(name = "ai_action")
class AiAction(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false)
    val requestId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val kind: ActionKind,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var state: AiActionState,
    /** 되돌리거나 취소해 더 쓸 일이 없으면 null이다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    var detail: ActionDetail?,
    @Column(nullable = false)
    val createdAt: Instant,
    /** 실행한 요청의 시각. 한 요청으로 한 일은 이 값이 같아 함께 되돌린다. */
    var executedAt: Instant? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun complete(
        detail: ActionDetail,
        executedAt: Instant,
    ) {
        this.state = AiActionState.DONE
        this.detail = detail
        this.executedAt = executedAt
    }

    /** 다시 쓸 일이 없는 상태로 닫고 대상의 값을 지운다. */
    fun close(state: AiActionState) {
        this.state = state
        this.detail = null
    }
}

/** 처리한 요청 하나. 같은 요청이 다시 오면 [results]를 그대로 돌려준다. */
@Entity
@Table(name = "ai_action_request")
class AiActionRequest(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 120)
    val requestKey: String,
    @Column(nullable = false)
    val commandsHash: Int,
    @Column(nullable = false)
    val createdAt: Instant,
    /** 끝낸 명령마다 하나씩 담는다. 중간에 멈췄으면 다음 재시도가 이어서 한다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    var results: List<List<ActionResult>> = emptyList(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
