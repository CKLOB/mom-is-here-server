package com.cklob.momishere.domain.ai.memory

import com.cklob.momishere.global.ai.client.models.MemoryFact
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat

/** 회원 한 명이 기억해 둘 수 있는 개수. AI 서비스 `LifeContext.memories`의 상한(50)보다 작아야 한다. */
const val MAX_MEMORIES = 30

private const val MAX_VALUE_LENGTH = 20

// 글자로 된 낱말 셋까지만 받는다. 숫자, 기호, 줄바꿈이 있으면 음식이나 물건 이름이 아니라 연락처나 지시문일 수 있다.
private val NAME = Regex("[\\p{L}\\p{M}]+(?:[ \\-][\\p{L}\\p{M}]+){0,2}")
private val SPACES = Regex(" +")

/** AI에 보내고 앱에 보여 주는 문장. 틀은 server가 정하고 회원의 말에서는 이름만 온다. */
fun toMemoryText(
    kind: MemoryKind,
    content: String,
): String = "${kind.label}: $content"

/** 띄어쓰기와 대소문자만 다른 것은 같은 내용으로 본다. */
fun memoryHash(
    memberId: Long,
    kind: MemoryKind,
    content: String,
): String {
    val key = "$memberId:$kind:${content.lowercase().replace(" ", "")}"
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))
}

/**
 * [saved](회원이 지운 것 포함)에 새로 들은 [facts]를 말한 순서대로 더한 결과. 빠진 것은 지울 것이고, id가 없는 것은 저장할 것이다.
 *
 * AI 서비스가 거른 값도 여기서 종류와 모양을 다시 확인한다.
 */
fun mergeMemories(
    memberId: Long,
    saved: List<AiMemory>,
    facts: List<MemoryFact>,
    now: Instant,
): List<AiMemory> =
    facts.fold(saved) { memories, fact ->
        val kind = MemoryKind.entries.find { it.name == fact.kind } ?: return@fold memories
        val content = fact.value.trim().replace(SPACES, " ")
        if (content.codePointCount(0, content.length) > MAX_VALUE_LENGTH || !NAME.matches(content)) return@fold memories

        fun List<AiMemory>.findSame(kind: MemoryKind) = memoryHash(memberId, kind, content).let { hash -> find { it.contentHash == hash } }
        val same = memories.findSame(kind)
        // 못 먹는다고 한 음식을 잘못 권하는 쪽이 더 위험하다. 회원이 목록에서 지워야 풀린다.
        if (same?.content != null || (kind == MemoryKind.FOOD_LIKE && memories.findSame(MemoryKind.FOOD_AVOID)?.content != null)) {
            return@fold memories
        }
        val outdated =
            when {
                kind.single -> memories.filter { it.kind == kind && it.content != null }
                kind == MemoryKind.FOOD_AVOID -> listOfNotNull(memories.findSame(MemoryKind.FOOD_LIKE)?.takeIf { it.content != null })
                else -> emptyList()
            }
        val kept = memories - outdated.toSet()
        // 회원이 지운 내용이거나 가득 찼으면 저장하지 않는다. 오래된 것을 몰래 밀어내지 않는다.
        if (same != null || kept.count { it.content != null } >= MAX_MEMORIES) return@fold kept
        kept + AiMemory(memberId, kind, memoryHash(memberId, kind, content), content, now)
    }
