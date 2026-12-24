package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.CloneStatus
import com.cklob.momishere.domain.ai.clone.ListClonesReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.context.toLifeText
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.connect.isCounterpartParent
import org.springframework.stereotype.Component

private const val MAX_PEOPLE_NAMES = 3
private const val MAX_PERSON_NAME_LENGTH = 10

private val EVERYONE = Regex("모두|전부|전체|다|everyone|all|みんな", RegexOption.IGNORE_CASE)
private val FAMILY = Regex("(?:우리\\s*)?(?:가족들?|식구들?)|(?:my\\s+)?family|家族", RegexOption.IGNORE_CASE)
private val FRIENDS = Regex("친구들|(?:my\\s+)?friends", RegexOption.IGNORE_CASE)
private val PARENTS = Regex("(?:우리\\s*)?부모님?|(?:my\\s+)?parents|両親", RegexOption.IGNORE_CASE)
private val CHILD = Regex("(?:우리\\s*)?(?:딸|아들|자녀|아이|애)|(?:my\\s+)?(?:son|daughter|child|kid)|娘|息子|子供", RegexOption.IGNORE_CASE)

/** 할머니와 시어머니처럼 다른 사람을 부르는 말은 뺀다. */
private val PARENT_CALLS =
    mapOf(
        ParentLabel.MOM to "엄마|(?<![할시])어머니|(?<![할시])어머님|\\b(?:mom|mommy|mum|mother)\\b|お母さん|ママ",
        ParentLabel.DAD to "아빠|(?<![할시])아버지|(?<![할시])아버님|\\b(?:dad|daddy|father)\\b|お父さん|パパ",
    )
private val CALLED = PARENT_CALLS.mapValues { Regex("(?:우리\\s*|my\\s+)?(?:${it.value})", RegexOption.IGNORE_CASE) }
private val NAMED = PARENT_CALLS.mapValues { Regex(it.value, RegexOption.IGNORE_CASE) }

/** 말한 이름이나 호칭으로 연결된 사람을 찾는다. 한 사람으로 정하지 못하면 고르지 않고 [ActionStatus.AMBIGUOUS]로 멈춘다. */
@Component
class ActionPeople(
    private val connectService: ConnectService,
    private val cloneService: CloneService,
) {
    fun connections(memberId: Long): List<ConnectionResDto> = connectService.listConnections(memberId)

    fun requireOne(
        memberId: Long,
        person: String?,
        people: List<ConnectionResDto>,
    ): ConnectionResDto =
        (person?.let { pick(memberId, it, people) } ?: people).let {
            it.singleOrNull()
                ?: throw unclear(it.ifEmpty { people })
        }

    /** [people] 중 [person]이 가리키는 사람. "가족"처럼 여럿을 부르는 말일 때만 여러 명이다. */
    fun pick(
        memberId: Long,
        person: String,
        people: List<ConnectionResDto>,
    ): List<ConnectionResDto> =
        when {
            EVERYONE.matches(person) -> people
            FAMILY.matches(person) -> people.filter { it.relationType != RelationType.FRIEND }
            FRIENDS.matches(person) -> people.filter { it.relationType == RelationType.FRIEND }
            PARENTS.matches(person) -> people.filter { it.isCounterpartParent() }
            else -> listOf(pickOne(memberId, person, people))
        }.ifEmpty { throw unclear(people) }

    private fun pickOne(
        memberId: Long,
        person: String,
        people: List<ConnectionResDto>,
    ): ConnectionResDto {
        val called = CALLED.entries.find { it.value.matches(person) }?.key
        val parents = if (called == null) emptyList() else findParents(memberId, called, people)
        val named = matchByName(person, people).ifEmpty { matchByName(person.removeSuffix("님"), people) }
        val children =
            if (CHILD.matches(person)) {
                people.filter {
                    it.relationType == RelationType.PARENT && !it.isCounterpartParent()
                }
            } else {
                emptyList()
            }
        val found = parents.ifEmpty { named }.ifEmpty { children }
        return found.singleOrNull() ?: throw unclear(found.ifEmpty { people })
    }

    private fun matchByName(
        person: String,
        people: List<ConnectionResDto>,
    ) = matchByTitle(person, people) { it.displayName.orEmpty() }

    /** 표시 이름에 호칭이 없으면 클론을 만들 때 정한 호칭을 본다. 둘 다 없는 부모는 다른 호칭으로 부르는 부모가 아닐 때만 고른다. */
    private fun findParents(
        memberId: Long,
        called: ParentLabel,
        people: List<ConnectionResDto>,
    ): List<ConnectionResDto> {
        val cloneLabels =
            cloneService
                .list(ListClonesReqDto(memberId))
                .filter { it.childMemberId == memberId && it.status != CloneStatus.RELEASED }
                .associate { it.parentMemberId to it.parentLabel }
        val labels =
            people.filter { it.isCounterpartParent() }.associateWith { parent ->
                NAMED.entries.find { it.value.containsMatchIn(parent.displayName.orEmpty()) }?.key
                    ?: cloneLabels[parent.counterpartMemberId]
            }
        return labels
            .filterValues { it == called }
            .ifEmpty { labels.filterValues { it == null } }
            .keys
            .toList()
    }

    private fun unclear(candidates: List<ConnectionResDto>) =
        ActionStop(ActionStatus.AMBIGUOUS, "받을 사람이 누구인지 분명하지 않아요. 누구인지 이름으로 알려 주세요.", candidates.take(5).map { it.shortName() })
}

fun ConnectionResDto.shortName(): String = displayName?.let { toLifeText(it, MAX_PERSON_NAME_LENGTH) } ?: "이름 없는 가족"

/** 앞의 세 명만 적는다. */
fun List<ConnectionResDto>.names(quote: String = ""): String =
    take(MAX_PEOPLE_NAMES).joinToString { quote + it.shortName() + quote } +
        if (size > MAX_PEOPLE_NAMES) " 외 ${size - MAX_PEOPLE_NAMES}명" else ""

fun List<ConnectionResDto>.toAudience(text: String) = ActionAudience(text, map { it.counterpartMemberId }.toSet())
